package com.example

import android.app.Application
import android.util.Range
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.mode.SportsModeController
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CapturePriority
import com.example.ui.components.CameraBottomBar
import com.example.ui.components.CameraQuickSettingsDrawer
import com.example.ui.components.CameraTopBar
import com.example.ui.components.CapturePriorityCard
import com.example.ui.components.MoreModeLiquidGlassDrawer
import com.example.ui.components.SettingsInfoTopic
import com.example.ui.components.SportsHudOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsModeAndCapturePriorityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `CapturePriority defaults to Standard (LATENCY) and renames labels across Settings, Quick Settings, and TopBar`() {
        var selectedPriority by mutableStateOf(CameraUiState().capturePriority)
        assertEquals(CapturePriority.LATENCY, selectedPriority)

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 400.dp, height = 800.dp)) {
                CapturePriorityCard(
                    selectedPriority = selectedPriority,
                    actualConfiguredSize = android.util.Size(4080, 3072),
                    onSelectPriority = { selectedPriority = it },
                    onShowInfo = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Hi-Res Detail").assertIsDisplayed()
        composeTestRule.onNodeWithText("Standard").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Maximize Quality").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Zero Shutter Lag").fetchSemanticsNodes().isEmpty())

        composeTestRule.onNodeWithText("Hi-Res Detail").performClick()
        assertEquals(CapturePriority.QUALITY, selectedPriority)

        val tooltipSummary = SettingsInfoTopic.CAPTURE_PRIORITY.explanation
        assertTrue(tooltipSummary.contains("Standard (Default)"))
        assertTrue(tooltipSummary.contains("4080 × 3072"))
        assertTrue(tooltipSummary.contains("Hi-Res Detail"))
    }

    @Test
    fun `QuickSettings and TopBar display Standard and Hi-Res badges cleanly`() {
        var state by mutableStateOf(CameraUiState())

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 400.dp, height = 800.dp)) {
                CameraTopBar(
                    uiState = state,
                    onCycleFlash = {},
                    onOpenSettings = {},
                    onCycleAspectRatio = {},
                    onToggleQuickSettings = {},
                    onToggleFilterSelector = {}
                )
                CameraQuickSettingsDrawer(
                    uiState = state,
                    onSelectTimer = {},
                    onSelectGrid = {},
                    onToggleLevel = {},
                    onToggleShutterSound = {},
                    onSelectCapturePriority = { state = state.copy(capturePriority = it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Standard").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hi-Res").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Quality").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Speed").fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithText("STANDARD").assertIsDisplayed()

        composeTestRule.onNodeWithText("Hi-Res").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("HI-RES").assertIsDisplayed()
    }

    @Test
    fun `MORE drawer puts SPORTS in 4th slot without COMING SOON and Sports HUD shows motion-freeze and burst counter`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PHOTO,
                isMoreDrawerExpanded = true
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 390.dp, height = 840.dp)) {
                MoreModeLiquidGlassDrawer(
                    expanded = state.isMoreDrawerExpanded,
                    activeMode = state.cameraMode,
                    supportedSlowMotionFps = listOf(120, 240),
                    onSelectMode = { mode ->
                        state = state.copy(cameraMode = mode, isMoreDrawerExpanded = false)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 186.dp, start = 16.dp, end = 16.dp)
                )
                if (state.cameraMode == CameraMode.SPORTS && !state.isMoreDrawerExpanded) {
                    SportsHudOverlay(
                        uiState = state,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 198.dp)
                    )
                }
                CameraBottomBar(
                    uiState = state,
                    onCaptureClick = {},
                    onModeSelect = { mode -> state = state.copy(cameraMode = mode) },
                    onToggleLens = {},
                    onZoomChange = {},
                    onThumbnailClick = {},
                    onExitMoreMode = { state = state.copy(cameraMode = CameraMode.PHOTO) },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
        composeTestRule.waitForIdle()

        val slowMoBounds = composeTestRule.onNodeWithTag("more_tile_slow_mo").fetchSemanticsNode().boundsInRoot
        val sportsBounds = composeTestRule.onNodeWithTag("more_tile_sports").fetchSemanticsNode().boundsInRoot
        val dualPhotoBounds = composeTestRule.onNodeWithTag("more_tile_dual_photo").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "SPORTS tile must be in row 2 (below SLOW-MO row 1)",
            sportsBounds.top > slowMoBounds.bottom - 1f
        )
        assertTrue(
            "SPORTS tile must occupy the 4th slot (left of DUAL CAM PHOTO in row 2)",
            sportsBounds.right <= dualPhotoBounds.left + 1f
        )
        composeTestRule.onNodeWithText("ACTION • BURST").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("COMING SOON").fetchSemanticsNodes().isEmpty())

        // Selecting SPORTS closes drawer and shows SPORTS dock pill with X button + Sports HUD pill
        composeTestRule.onNodeWithTag("more_tile_sports").performClick()
        composeTestRule.waitForIdle()

        assertEquals(CameraMode.SPORTS, state.cameraMode)
        composeTestRule.onNodeWithTag("more_mode_exit_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sports_hud_pill").assertIsDisplayed()
        composeTestRule.onNodeWithText("⚡ 1/1000s • HOLD FOR BURST").assertIsDisplayed()

        // Active burst state switches pill to BURST • 05 and renders radial progress ring
        state = state.copy(isSportsBurstActive = true, sportsBurstCount = 5)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("BURST • 05").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sports_burst_progress_ring").assertIsDisplayed()
    }

    @Test
    fun `SportsModeController computeMotionFreezeExposure prioritizes 1_1000s to 1_2000s clamped to sensor ranges`() {
        val expRange = Range(200_000L, 1_000_000_000L)
        val isoRange = Range(50, 6400)

        // Bright scene (1/2000s at ISO 100): chooses 1/2000s (500_000 ns)
        val bright = SportsModeController.computeMotionFreezeExposure(
            autoExposureNs = 1_000_000L,
            autoIso = 100,
            exposureRangeNs = expRange,
            isoRange = isoRange
        )
        assertEquals(500_000L, bright.exposureTimeNs)
        assertEquals(200, bright.iso)
        assertEquals("1/2000s", bright.formattedShutterText)

        // Indoor scene (1/30s at ISO 200): picks 1/1000s and scales ISO upward within hardware limits
        val indoor = SportsModeController.computeMotionFreezeExposure(
            autoExposureNs = 33_333_333L,
            autoIso = 200,
            exposureRangeNs = expRange,
            isoRange = isoRange
        )
        assertEquals(1_000_000L, indoor.exposureTimeNs)
        assertEquals(6400, indoor.iso)
        assertEquals("1/1000s", indoor.formattedShutterText)

        // Hardware clamp check when sensor min exposure is 1/800s (1_250_000 ns)
        val limitedRange = Range(1_250_000L, 500_000_000L)
        val clamped = SportsModeController.computeMotionFreezeExposure(
            autoExposureNs = 10_000_000L,
            autoIso = 100,
            exposureRangeNs = limitedRange,
            isoRange = Range(100, 1600)
        )
        assertEquals(1_250_000L, clamped.exposureTimeNs)
        assertTrue(clamped.iso in 100..1600)
    }

    @Test
    fun `computeStillCaptureMode selects ZERO_SHUTTER_LAG in Standard mode with Flash OFF and ZSL support`() {
        // Standard mode + Flash OFF + ZSL supported -> CAPTURE_MODE_ZERO_SHUTTER_LAG
        assertEquals(
            androidx.camera.core.ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
            com.example.ui.components.computeStillCaptureMode(
                capturePriority = CapturePriority.LATENCY,
                isSportsMode = false,
                isNightMode = false,
                isHdrEnabled = false,
                isFlashOff = true,
                isZslSupported = true
            )
        )
        // Standard mode + Flash ON -> falls back to CAPTURE_MODE_MINIMIZE_LATENCY
        assertEquals(
            androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            com.example.ui.components.computeStillCaptureMode(
                capturePriority = CapturePriority.LATENCY,
                isSportsMode = false,
                isNightMode = false,
                isHdrEnabled = false,
                isFlashOff = false,
                isZslSupported = true
            )
        )
        // Night mode -> never uses ZSL
        assertEquals(
            androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            com.example.ui.components.computeStillCaptureMode(
                capturePriority = CapturePriority.LATENCY,
                isSportsMode = false,
                isNightMode = true,
                isHdrEnabled = false,
                isFlashOff = true,
                isZslSupported = true
            )
        )
        // Hi-Res mode -> CAPTURE_MODE_MAXIMIZE_QUALITY
        assertEquals(
            androidx.camera.core.ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            com.example.ui.components.computeStillCaptureMode(
                capturePriority = CapturePriority.QUALITY,
                isSportsMode = false,
                isNightMode = false,
                isHdrEnabled = false,
                isFlashOff = true,
                isZslSupported = true
            )
        )
    }

    @Test
    fun `Standard mode keeps shutter spinner hidden while saving and allows rapid-fire taps`() {
        var clickCount = 0
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PHOTO,
                capturePriority = CapturePriority.LATENCY,
                isCapturing = true,
                isShutterSpinnerVisible = false,
                isSavingMedia = true,
                inFlightCapturesCount = 2
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 390.dp, height = 840.dp)) {
                CameraBottomBar(
                    uiState = state,
                    onCaptureClick = {
                        clickCount++
                        state = state.copy(isCapturing = true, isShutterSpinnerVisible = false)
                    },
                    onModeSelect = {},
                    onToggleLens = {},
                    onZoomChange = {},
                    onThumbnailClick = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
        composeTestRule.waitForIdle()

        // Unlocking after the 120ms pulse allows immediate consecutive taps even while background saves are still in-flight
        state = state.copy(isCapturing = false, isShutterSpinnerVisible = false, isSavingMedia = true, inFlightCapturesCount = 2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_shutter_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, clickCount)

        state = state.copy(isCapturing = false, isShutterSpinnerVisible = false, isSavingMedia = true, inFlightCapturesCount = 3)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_shutter_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, clickCount)
    }
}
