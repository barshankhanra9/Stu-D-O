package com.example

import android.graphics.Bitmap
import android.graphics.Color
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
import com.example.mode.MultiDirectionStripStitcher
import com.example.mode.PanoramaSweepTracker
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanoramaUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `sweep tracker locks 4 ways after 6 deg ignores pauses or reversals and auto finishes at 180 deg`() {
        val tracker = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.AUTO_DETECTING, tracker.direction)

        // Small 3 deg pan captures strip but stays AUTO_DETECTING
        val r1 = tracker.onAngularDelta(3.1f, 0.2f)
        assertEquals(PanoramaDirection.AUTO_DETECTING, r1.direction)
        assertTrue(r1.shouldCaptureStrip)
        assertFalse(r1.keepLevelWarning)

        // Crossing 6 deg locks LEFT_TO_RIGHT
        val r2 = tracker.onAngularDelta(3.1f, 0.3f)
        assertEquals(PanoramaDirection.LEFT_TO_RIGHT, r2.direction)
        assertTrue(r2.justLockedDirection)
        assertTrue(r2.shouldCaptureStrip)

        // Pause (0 deg delta) -> no strip trigger
        val pause = tracker.onAngularDelta(0f, 0f)
        assertFalse(pause.shouldCaptureStrip)

        // Backward sweep -> ignored
        val back1 = tracker.onAngularDelta(-4.0f, 0f)
        assertFalse(back1.shouldCaptureStrip)
        val back2 = tracker.onAngularDelta(2.0f, 0f)
        assertFalse(back2.shouldCaptureStrip)

        // Tilt > 4 deg triggers KEEP LEVEL warning
        val tilted = tracker.onAngularDelta(1.0f, 4.2f)
        assertTrue(tilted.keepLevelWarning)

        // Return level & sweep to 180 deg -> auto finish
        var finished = false
        var steps = 0
        while (!finished && steps < 100) {
            val res = tracker.onAngularDelta(3.0f, if (steps == 0) -4.2f else 0f)
            if (res.shouldAutoFinish) finished = true
            steps++
        }
        assertTrue("Expected auto-finish when reaching 180°", finished)

        // Verify remaining 3 directions
        val rtl = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.RIGHT_TO_LEFT, rtl.onAngularDelta(-6.5f, 0f).direction)

        val btt = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.BOTTOM_TO_TOP, btt.onAngularDelta(0.5f, 6.5f).direction)

        val ttb = PanoramaSweepTracker()
        assertEquals(PanoramaDirection.TOP_TO_BOTTOM, ttb.onAngularDelta(-0.4f, -6.5f).direction)
    }

    @Test
    fun `narrow strip stitcher aligns shaken horizontal and vertical strips with feathering`() {
        val worldW = 640
        val worldH = 640
        val worldPixels = IntArray(worldW * worldH)
        for (y in 0 until worldH) {
            for (x in 0 until worldW) {
                val r = (90 + 70 * sin(x * 0.045) + 45 * cos(y * 0.055)).toInt().coerceIn(10, 240)
                val g = (100 + 60 * cos(x * 0.032 - y * 0.04) + 35 * sin((x + y) * 0.07)).toInt().coerceIn(10, 240)
                val b = (115 + 65 * sin(y * 0.048 + x * 0.025) + 30 * cos(x * 0.085)).toInt().coerceIn(10, 240)
                val landmark = if (x % 43 in 0..3 && y % 53 in 0..12) 40 else 0
                worldPixels[y * worldW + x] = Color.rgb(
                    (r + landmark).coerceIn(0, 255),
                    (g + landmark / 2).coerceIn(0, 255),
                    (b - landmark / 3).coerceIn(0, 255)
                )
            }
        }

        fun extractFrame(ox: Int, oy: Int, w: Int = 360, h: Int = 240): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val px = IntArray(w * h)
            for (y in 0 until h) {
                val srcRow = (y + oy).coerceIn(0, worldH - 1) * worldW
                for (x in 0 until w) {
                    px[y * w + x] = worldPixels[srcRow + (x + ox).coerceIn(0, worldW - 1)]
                }
            }
            bmp.setPixels(px, 0, w, 0, 0, w, h)
            return bmp
        }

        // Test horizontal LEFT_TO_RIGHT narrow strips (~18% width = 65px) with ±10px handshake jitter
        val hSession = MultiDirectionStripStitcher.IncrementalStitchSession(
            direction = PanoramaDirection.LEFT_TO_RIGHT,
            expectedStepDeg = 3.0f
        )
        val hFrames = listOf(
            extractFrame(120, 120),
            extractFrame(140, 128),
            extractFrame(160, 114),
            extractFrame(180, 122)
        )
        hFrames.forEachIndexed { idx, bmp ->
            val strip = MultiDirectionStripStitcher.extractCenterStrip(
                bitmap = bmp,
                direction = PanoramaDirection.LEFT_TO_RIGHT,
                angleDeg = idx * 3f
            )
            assertEquals(65, strip.width)
            assertTrue(hSession.appendStrip(strip))
            bmp.recycle()
        }
        val hPreview = hSession.renderLivePreviewBitmap()
        assertNotNull("Expected live preview bitmap during sweep", hPreview)
        hPreview?.recycle()

        val hFinal = hSession.finalizeBitmap()
        assertNotNull(hFinal)
        assertTrue("Horizontal panorama should grow wider (${hFinal!!.width})", hFinal.width >= 100)
        hFinal.recycle()

        // Test vertical BOTTOM_TO_TOP narrow strips (~18% height = 65px of 240x360)
        val vSession = MultiDirectionStripStitcher.IncrementalStitchSession(
            direction = PanoramaDirection.BOTTOM_TO_TOP,
            expectedStepDeg = 3.0f
        )
        val vFrames = listOf(
            extractFrame(140, 220, w = 240, h = 360),
            extractFrame(148, 200, w = 240, h = 360),
            extractFrame(134, 180, w = 240, h = 360),
            extractFrame(142, 160, w = 240, h = 360)
        )
        vFrames.forEachIndexed { idx, bmp ->
            val strip = MultiDirectionStripStitcher.extractCenterStrip(
                bitmap = bmp,
                direction = PanoramaDirection.BOTTOM_TO_TOP,
                angleDeg = idx * 3f
            )
            assertEquals(65, strip.height)
            assertTrue(vSession.appendStrip(strip))
            bmp.recycle()
        }
        val vFinal = vSession.finalizeBitmap()
        assertNotNull(vFinal)
        assertTrue("Vertical panorama should grow taller (${vFinal!!.height})", vFinal.height >= 100)
        vFinal.recycle()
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

        // Horizontal locked state with > 4° tilt triggers KEEP LEVEL + live preview image
        composeRule.runOnUiThread {
            previewHolder.value = previewBmp
            uiStateHolder.value = CameraUiState(
                cameraMode = CameraMode.PANORAMA,
                isPanoramaCapturing = true,
                panoramaDirection = PanoramaDirection.LEFT_TO_RIGHT,
                panoramaSweepAngleDegrees = 45f,
                panoramaFramesCaptured = 16,
                panoramaTiltDegrees = 5.4f,
                panoramaKeepLevelWarning = true
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("panorama_keep_level_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("panorama_live_preview_image").assertIsDisplayed()
        composeRule.onNodeWithTag("panorama_directional_chevron").assertIsDisplayed()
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
                panoramaDirection = PanoramaDirection.BOTTOM_TO_TOP,
                panoramaSweepAngleDegrees = 60f,
                panoramaFramesCaptured = 21
            )
        }
        composeRule.waitForIdle()
        val vertBounds = composeRule.onNodeWithTag("panorama_guide_strip").getUnclippedBoundsInRoot()
        assertTrue(
            "Vertical guide strip should be taller than wide",
            (vertBounds.bottom - vertBounds.top) > (vertBounds.right - vertBounds.left)
        )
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

        // Positioned to the right of STU•D•O capsule at top-left
        assertTrue(
            "Expected pill to start beside brand capsule right edge, initial left=${initialBounds.left}",
            initialBounds.left.value > 30f
        )
        assertTrue(
            "Expected pill to sit in the top bar region, initial top=${initialBounds.top}",
            initialBounds.top.value < 60f
        )

        // Drag diagonally toward middle of viewfinder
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

        // Clicking dragged pill still resumes editing
        pillNode.performClick()
        assertTrue("Expected clicking dragged Resume Edit pill to trigger onResume", resumed)
    }

    private fun Modifier_fillMaxSize_helper(): androidx.compose.ui.Modifier {
        return androidx.compose.ui.Modifier.fillMaxSize()
    }
}
