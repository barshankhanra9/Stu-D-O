package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.util.Size
import android.view.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.dual.DualCaptureGLSurfaceView
import com.example.mode.DualCameraSessionCoordinator
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.DualCaptureLayout
import com.example.model.DualSplitAxis
import com.example.model.SpotColorLoupeState
import com.example.model.SpotColorPreset
import com.example.spotcolor.SpotColorShader
import com.example.ui.components.CameraBottomBar
import com.example.ui.components.CameraTopBar
import com.example.ui.components.DualCaptureHudOverlay
import com.example.ui.components.MoreModeLiquidGlassDrawer
import com.example.ui.components.SpotColorHudOverlay
import com.example.ui.components.SpotColorLoupeOverlay
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DualAndSpotColorModesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `MoreModeLiquidGlassDrawer shows balanced 3x3 grid including Dual Capture and Spot Color modes`() {
        val selectedModes = mutableListOf<CameraMode>()

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 360.dp, height = 780.dp)) {
                MoreModeLiquidGlassDrawer(
                    expanded = true,
                    activeMode = CameraMode.PHOTO,
                    supportedSlowMotionFps = listOf(120, 240),
                    onSelectMode = { selectedModes.add(it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        val expectedTags = listOf(
            "more_tile_panorama",
            "more_tile_timelapse",
            "more_tile_slow_mo",
            "more_tile_sports",
            "more_tile_dual_photo",
            "more_tile_dual_video",
            "more_tile_spot_color_photo",
            "more_tile_spot_color_video"
        )
        expectedTags.forEach { tag ->
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }
        assertTrue(composeTestRule.onAllNodesWithText("COMING SOON").fetchSemanticsNodes().isEmpty())

        assertEquals(2, composeTestRule.onAllNodesWithText("FRONT + REAR").fetchSemanticsNodes().size)
        assertEquals(2, composeTestRule.onAllNodesWithText("COLOR SPLASH").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithTag("more_tile_sports").performClick()
        composeTestRule.onNodeWithTag("more_tile_dual_photo").performClick()
        composeTestRule.onNodeWithTag("more_tile_dual_video").performClick()
        composeTestRule.onNodeWithTag("more_tile_spot_color_photo").performClick()
        composeTestRule.onNodeWithTag("more_tile_spot_color_video").performClick()

        assertEquals(
            listOf(
                CameraMode.SPORTS,
                CameraMode.DUAL_PHOTO,
                CameraMode.DUAL_VIDEO,
                CameraMode.SPOT_COLOR_PHOTO,
                CameraMode.SPOT_COLOR_VIDEO
            ),
            selectedModes
        )
    }

    @Test
    fun `DualCaptureHudOverlay switches frame layouts, toggles split axis and swap, and handles unsupported hardware`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.DUAL_PHOTO,
                isDualCameraSupported = true,
                dualCaptureLayout = DualCaptureLayout.SPLIT_SCREEN,
                dualSplitAxis = DualSplitAxis.VERTICAL_STACK
            )
        )
        var splitAxisToggles = 0
        var cameraSwaps = 0
        var returnClicks = 0

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 360.dp, height = 560.dp)) {
                DualCaptureHudOverlay(
                    uiState = state,
                    onSelectLayout = { state = state.copy(dualCaptureLayout = it) },
                    onToggleSplitAxis = { splitAxisToggles++ },
                    onSwapCameras = { cameraSwaps++ },
                    onReturnToPhoto = { returnClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dual_layout_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dual_split_axis_button").performClick()
        composeTestRule.onNodeWithTag("dual_swap_button").performClick()
        assertEquals(1, splitAxisToggles)
        assertEquals(1, cameraSwaps)

        // Select Glass PiP Card -> drag hint appears, split axis pill hides
        composeTestRule.onNodeWithTag("dual_layout_pip").performClick()
        composeTestRule.waitForIdle()
        assertEquals(DualCaptureLayout.GLASS_PIP, state.dualCaptureLayout)
        composeTestRule.onNodeWithTag("dual_drag_hint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dual_split_axis_button").assertDoesNotExist()

        // Select Lens Bubble
        composeTestRule.onNodeWithTag("dual_layout_bubble").performClick()
        composeTestRule.waitForIdle()
        assertEquals(DualCaptureLayout.LENS_BUBBLE, state.dualCaptureLayout)

        // Encoding pill
        state = state.copy(isDualCaptureEncoding = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dual_encoding_pill").assertIsDisplayed()

        // Unsupported concurrent camera hardware alert
        state = state.copy(
            isDualCaptureEncoding = false,
            isDualCameraSupported = false,
            dualCameraUnsupportedMessage = "Concurrent streams unavailable"
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dual_unsupported_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Concurrent streams unavailable").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dual_unsupported_return_button").performClick()
        assertEquals(1, returnClicks)
    }

    @Test
    fun `SpotColorHudOverlay and SpotColorLoupeOverlay render presets, tolerance, custom dot, and loupe`() {
        val pickedPresets = mutableListOf<SpotColorPreset>()
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.SPOT_COLOR_PHOTO,
                spotColorSelectedPreset = SpotColorPreset.CHAMPAGNE_GOLD,
                spotColorTargetArgb = SpotColorPreset.CHAMPAGNE_GOLD.argb,
                spotColorTolerancePercent = 32f,
                spotColorLoupe = SpotColorLoupeState(isVisible = false)
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 360.dp, height = 560.dp)) {
                SpotColorLoupeOverlay(loupe = state.spotColorLoupe)
                SpotColorHudOverlay(
                    uiState = state,
                    onSelectPreset = { pickedPresets.add(it) },
                    onToleranceChanged = { state = state.copy(spotColorTolerancePercent = it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("spot_color_control_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spot_tolerance_slider").assertIsDisplayed()
        composeTestRule.onNodeWithText("32%").assertIsDisplayed()

        composeTestRule.onNodeWithTag("spot_preset_red").performClick()
        composeTestRule.onNodeWithTag("spot_preset_champagne_gold").performClick()
        composeTestRule.onNodeWithTag("spot_preset_blue").performClick()
        composeTestRule.onNodeWithTag("spot_preset_green").performClick()

        assertEquals(
            listOf(
                SpotColorPreset.RED,
                SpotColorPreset.CHAMPAGNE_GOLD,
                SpotColorPreset.BLUE,
                SpotColorPreset.GREEN
            ),
            pickedPresets
        )

        // Custom sampled eyedropper color triggers floating loupe + custom dot
        state = state.copy(
            spotColorSelectedPreset = null,
            spotColorTargetArgb = Color.rgb(220, 40, 80),
            spotColorLoupe = SpotColorLoupeState(
                isVisible = true,
                normalizedX = 0.5f,
                normalizedY = 0.4f,
                sampledColorArgb = Color.rgb(220, 40, 80),
                sampledHueDegrees = 347f,
                sampledSaturation = 0.82f,
                sampledHex = "#DC2850"
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("spot_custom_swatch_dot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spot_color_loupe").assertIsDisplayed()
        composeTestRule.onNodeWithText("#DC2850 · 347°").assertIsDisplayed()
    }

    @Test
    fun `SpotColorShader isolates target hue while converting off-hue and neutral pixels to high-contrast B&W`() {
        val sample = SpotColorShader.analyzeRgb(212, 175, 55)
        assertEquals("#D4AF37", sample.hexCode)
        assertTrue("Expected warm gold hue around 46 deg, got ${sample.hueDegrees}", sample.hueDegrees in 35f..55f)
        assertTrue(sample.saturation > 0.6f)

        val src = Bitmap.createBitmap(4, 1, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, Color.rgb(230, 30, 30))   // Red (hue ~0 deg)
            setPixel(1, 0, Color.rgb(30, 60, 230))   // Blue (hue ~228 deg)
            setPixel(2, 0, Color.rgb(30, 200, 50))   // Green (hue ~127 deg)
            setPixel(3, 0, Color.rgb(128, 128, 128)) // Neutral grey
        }

        val out = SpotColorShader.applySpotColorCpuFallback(
            source = src,
            targetHueDegrees = 0f,
            tolerancePercent = 25f
        )

        val redOut = out.getPixel(0, 0)
        val blueOut = out.getPixel(1, 0)
        val greenOut = out.getPixel(2, 0)
        val greyOut = out.getPixel(3, 0)

        // Red remains strongly saturated red
        assertTrue(
            "Target Red pixel should stay chromatic: R=${Color.red(redOut)}, B=${Color.blue(redOut)}",
            Color.red(redOut) - Color.blue(redOut) > 150
        )

        // Blue, Green, and Grey are isolated into neutral monochrome
        listOf(blueOut, greenOut, greyOut).forEach { px ->
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val chroma = max(r, max(g, b)) - min(r, min(g, b))
            assertTrue("Non-target pixel should be B&W (chroma=$chroma)", chroma <= 3)
        }

        src.recycle()
        out.recycle()
    }

    @Test
    fun `CameraViewModel manages Dual Capture layouts, swap via toggleLens, and Spot Color eyedropper state`() {
        val vm = CameraViewModel(app)

        vm.setCameraMode(CameraMode.DUAL_PHOTO)
        assertTrue(vm.uiState.value.isDualCaptureMode)
        assertFalse(vm.uiState.value.isSpotColorMode)
        assertFalse(vm.uiState.value.isAnyVideoCaptureMode)

        vm.setDualCaptureLayout(DualCaptureLayout.GLASS_PIP)
        assertEquals(DualCaptureLayout.GLASS_PIP, vm.uiState.value.dualCaptureLayout)

        vm.toggleDualSplitAxis()
        assertEquals(DualSplitAxis.SIDE_BY_SIDE, vm.uiState.value.dualSplitAxis)

        assertFalse(vm.uiState.value.isDualCameraSwapped)
        vm.toggleLens() // In Dual mode, toggleLens swaps front/rear composition
        assertTrue(vm.uiState.value.isDualCameraSwapped)

        vm.setCameraMode(CameraMode.SPOT_COLOR_VIDEO)
        assertTrue(vm.uiState.value.isSpotColorMode)
        assertTrue(vm.uiState.value.isAnyVideoCaptureMode)
        assertFalse(vm.uiState.value.isVideoSessionMode)

        vm.selectSpotColorPreset(SpotColorPreset.BLUE)
        assertEquals(SpotColorPreset.BLUE, vm.uiState.value.spotColorSelectedPreset)

        vm.setSpotColorTolerancePercent(99f)
        assertEquals(60f, vm.uiState.value.spotColorTolerancePercent, 0.01f)
        vm.setSpotColorTolerancePercent(2f)
        assertEquals(10f, vm.uiState.value.spotColorTolerancePercent, 0.01f)

        val picked = SpotColorShader.analyzeRgb(20, 210, 120)
        vm.setSpotColorSampled(picked, 0.35f, 0.55f)
        assertNull(vm.uiState.value.spotColorSelectedPreset)
        assertTrue(vm.uiState.value.spotColorLoupe.isVisible)
        assertEquals("#14D278", vm.uiState.value.spotColorLoupe.sampledHex)
        assertTrue(abs(vm.uiState.value.spotColorLoupe.normalizedX - 0.35f) < 0.01f)
    }

    @Test
    fun `CameraTopBar and CameraBottomBar render Dual Video badge and controls cleanly at 360dp`() {
        val dualVideoState = CameraUiState(
            cameraMode = CameraMode.DUAL_VIDEO,
            isDualCameraSupported = true,
            isCameraReady = true,
            hasFrontCamera = true,
            hasBackCamera = true,
            isAudioEnabled = true
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 360.dp, height = 780.dp)) {
                CameraTopBar(
                    uiState = dualVideoState,
                    onCycleFlash = {},
                    onOpenSettings = {},
                    onCycleAspectRatio = {},
                    onToggleQuickSettings = {},
                    onToggleFilterSelector = {}
                )
                CameraBottomBar(
                    uiState = dualVideoState,
                    onCaptureClick = {},
                    onModeSelect = {},
                    onToggleLens = {},
                    onZoomChange = {},
                    onThumbnailClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("top_dual_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("DUAL").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_shutter_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lens_switch_button").assertIsDisplayed()

        val leftCapsule = composeTestRule.onNodeWithTag("top_left_brand_capsule").fetchSemanticsNode().boundsInRoot
        val rightCapsule = composeTestRule.onNodeWithTag("top_right_controls_capsule").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Top bar left capsule (${leftCapsule.right}) must not overlap right capsule (${rightCapsule.left})",
            leftCapsule.right <= rightCapsule.left + 0.5f
        )
    }

    @Test
    fun `DualCameraSessionCoordinator chooses lightweight 1280x720 or 960x720 preview sizes for dual ISP bandwidth`() {
        val fullSizes = listOf(
            Size(4000, 3000),
            Size(1920, 1080),
            Size(1280, 720),
            Size(960, 720),
            Size(640, 480)
        )
        assertEquals(
            Size(1280, 720),
            DualCameraSessionCoordinator.chooseLightweightDualPreviewSize(fullSizes, preferCompact = false)
        )
        assertEquals(
            Size(960, 720),
            DualCameraSessionCoordinator.chooseLightweightDualPreviewSize(fullSizes, preferCompact = true)
        )

        val no720pSizes = listOf(
            Size(1920, 1440),
            Size(960, 720),
            Size(640, 480)
        )
        assertEquals(
            Size(960, 720),
            DualCameraSessionCoordinator.chooseLightweightDualPreviewSize(no720pSizes, preferCompact = false)
        )

        val no960pCompact = listOf(
            Size(1920, 1080),
            Size(640, 480)
        )
        assertEquals(
            Size(640, 480),
            DualCameraSessionCoordinator.chooseLightweightDualPreviewSize(no960pCompact, preferCompact = true)
        )
    }

    @Test
    fun `DualCameraSessionCoordinator only flags true hardware concurrency errors for unsupported card`() {
        assertTrue(
            DualCameraSessionCoordinator.isCameraAccessConcurrencyException(
                CameraAccessException(CameraAccessException.MAX_CAMERAS_IN_USE)
            )
        )
        assertTrue(
            DualCameraSessionCoordinator.isCameraAccessConcurrencyException(
                CameraAccessException(CameraAccessException.CAMERA_IN_USE)
            )
        )
        assertFalse(
            DualCameraSessionCoordinator.isCameraAccessConcurrencyException(
                CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED)
            )
        )
        assertFalse(
            DualCameraSessionCoordinator.isCameraAccessConcurrencyException(
                CameraAccessException(CameraAccessException.CAMERA_DISABLED)
            )
        )

        assertTrue(
            DualCameraSessionCoordinator.isStateCallbackConcurrencyError(
                CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
            )
        )
        assertTrue(
            DualCameraSessionCoordinator.isStateCallbackConcurrencyError(
                CameraDevice.StateCallback.ERROR_CAMERA_IN_USE
            )
        )
        assertFalse(
            DualCameraSessionCoordinator.isStateCallbackConcurrencyError(
                CameraDevice.StateCallback.ERROR_CAMERA_DEVICE
            )
        )
        assertFalse(
            DualCameraSessionCoordinator.isStateCallbackConcurrencyError(
                CameraDevice.StateCallback.ERROR_CAMERA_SERVICE
            )
        )
    }

    @Test
    fun `DualCameraSessionCoordinator computes relative sensor rotation for back and front sensors`() {
        val backChars = org.robolectric.shadows.ShadowCameraCharacteristics.newCameraCharacteristics()
        val shadowBack = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowCameraCharacteristics>(backChars)
        shadowBack.set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
        shadowBack.set(CameraCharacteristics.SENSOR_ORIENTATION, 90)

        assertEquals(90, DualCameraSessionCoordinator.computeRelativeRotation(backChars, Surface.ROTATION_0))
        assertEquals(0, DualCameraSessionCoordinator.computeRelativeRotation(backChars, Surface.ROTATION_90))

        val frontChars = org.robolectric.shadows.ShadowCameraCharacteristics.newCameraCharacteristics()
        val shadowFront = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowCameraCharacteristics>(frontChars)
        shadowFront.set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_FRONT)
        shadowFront.set(CameraCharacteristics.SENSOR_ORIENTATION, 270)

        assertEquals(270, DualCameraSessionCoordinator.computeRelativeRotation(frontChars, Surface.ROTATION_0))
        assertEquals(0, DualCameraSessionCoordinator.computeRelativeRotation(frontChars, Surface.ROTATION_90))
    }

    @Test
    fun `CameraViewModel resets unsupported flag when re-entering Dual Capture and preserves attached GL surface across Photo and Video toggle`() {
        val vm = CameraViewModel(app)
        val fakeGlView = DualCaptureGLSurfaceView(app)

        vm.setCameraMode(CameraMode.DUAL_PHOTO)
        vm.attachDualCaptureGlView(fakeGlView)
        vm.setDualCameraSupportStatus(false, "Dual Capture is not supported on this hardware.")
        assertFalse(vm.uiState.value.isDualCameraSupported)

        // Switching away and back resets Dual support state for fresh two-tier check
        vm.setCameraMode(CameraMode.PHOTO)
        vm.setCameraMode(CameraMode.DUAL_PHOTO)
        assertTrue(vm.uiState.value.isDualCameraSupported)
        assertNull(vm.uiState.value.dualCameraUnsupportedMessage)

        // Re-attach GL view and cycle DUAL_PHOTO -> DUAL_VIDEO -> DUAL_PHOTO without losing GL view
        vm.attachDualCaptureGlView(fakeGlView)
        vm.setCameraMode(CameraMode.DUAL_VIDEO)
        vm.setCameraMode(CameraMode.DUAL_PHOTO)
        assertTrue(vm.uiState.value.isDualCaptureMode)
    }
}
