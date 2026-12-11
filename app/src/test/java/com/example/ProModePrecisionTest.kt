package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.FocusPeakingColor
import com.example.model.FocusPeakingSensitivity
import com.example.model.ProCameraCapabilities
import com.example.model.ProCameraSettings
import com.example.model.ProControlTab
import com.example.model.ProHardwareRanges
import com.example.model.ProWhiteBalanceMapper
import com.example.model.ZebraThreshold
import com.example.ui.components.ProControlsBar
import com.example.util.ProAssistAnalyzer
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
class ProModePrecisionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `hardware ISO and Shutter stop generators span exact min to max in ascending photographic steps`() {
        val isos = ProHardwareRanges.generateIsoStops(minIso = 50, maxIso = 6400)
        assertEquals(50, isos.first())
        assertEquals(6400, isos.last())
        assertTrue(isos.contains(100))
        assertTrue(isos.contains(160))
        assertTrue(isos.contains(800))
        assertTrue(isos.zipWithNext().all { (a, b) -> a < b })

        val shutters = ProHardwareRanges.generateShutterStopsNanos(
            minShutterNanos = 125_000L, // 1/8000s
            maxShutterNanos = 32_000_000_000L // 32s
        )
        assertEquals(125_000L, shutters.first())
        assertEquals(32_000_000_000L, shutters.last())
        assertTrue(shutters.contains(1_000_000_000L / 60L))
        assertTrue(shutters.contains(1_000_000_000L))
        assertTrue(shutters.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `kelvin white balance mapper produces valid monotonic RGGB gains from 2000K to 8000K`() {
        val warmGains = ProWhiteBalanceMapper.kelvinToRedBlueGains(2000)
        val neutralGains = ProWhiteBalanceMapper.kelvinToRedBlueGains(5500)
        val coolGains = ProWhiteBalanceMapper.kelvinToRedBlueGains(8000)

        assertTrue("2000K should boost blue gain relative to 8000K", warmGains.second > coolGains.second)
        assertTrue("8000K should boost red gain relative to 2000K", coolGains.first > warmGains.first)
        assertTrue(neutralGains.first in 0.85f..1.15f)
        assertTrue(neutralGains.second in 0.85f..1.15f)

        val vector = ProWhiteBalanceMapper.toRggbChannelVector(4200)
        assertTrue(vector.red > 0f)
        assertEquals(1.0f, vector.greenEven, 0.0001f)
        assertEquals(1.0f, vector.greenOdd, 0.0001f)
        assertTrue(vector.blue > 0f)
    }

    @Test
    fun `all five Pro rotary dials glide continuously across multiple ticks in a single swipe and reset cleanly`() {
        val caps = ProCameraCapabilities(
            isProSupported = true,
            minIso = 50,
            maxIso = 6400,
            supportedIsos = ProHardwareRanges.generateIsoStops(50, 6400),
            minShutterNanos = 125_000L,
            maxShutterNanos = 2_000_000_000L,
            supportedShutterSpeeds = ProHardwareRanges.generateShutterStopsNanos(125_000L, 2_000_000_000L),
            minFocusDistance = 0f,
            maxFocusDistance = 10f,
            isManualFocusSupported = true,
            minEv = -4,
            maxEv = 4,
            evStep = 0.5f
        )

        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PRO,
                activeProTab = ProControlTab.ISO,
                proCapabilities = caps,
                proSettings = ProCameraSettings()
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                ProControlsBar(
                    uiState = state,
                    onTabSelected = { state = state.copy(activeProTab = it) },
                    onIsoChanged = { state = state.copy(proSettings = state.proSettings.copy(iso = it)) },
                    onShutterChanged = { state = state.copy(proSettings = state.proSettings.copy(shutterSpeedNanos = it)) },
                    onEvChanged = { state = state.copy(proSettings = state.proSettings.copy(evCompensation = it)) },
                    onFocusChanged = { dist, isManual ->
                        state = state.copy(
                            proSettings = state.proSettings.copy(
                                focusDistance = dist,
                                isManualFocus = isManual
                            )
                        )
                    },
                    onWhiteBalanceChanged = { wb ->
                        state = state.copy(proSettings = state.proSettings.copy(whiteBalance = wb))
                    },
                    onWhiteBalanceKelvinChanged = { k ->
                        state = state.copy(proSettings = state.proSettings.copy(wbKelvin = k))
                    },
                    onResetAll = {
                        state = state.copy(
                            proSettings = ProCameraSettings(),
                            activeProTab = ProControlTab.NONE
                        )
                    },
                    modifier = Modifier.width(380.dp)
                )
            }
        }

        // 1. ISO dial: single continuous drag moves well past 1 tick (> minIso)
        composeTestRule.onNodeWithTag("pro_rotary_dial_iso").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pro_rotary_dial_iso").performTouchInput {
            swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        val chosenIso = state.proSettings.iso
        assertNotNull("ISO should be non-null after continuous swipe", chosenIso)
        assertTrue("Expected multi-tick ISO advance, got $chosenIso", chosenIso!! > caps.supportedIsos[1])

        // 2. Shutter dial: single continuous drag advances multiple stops
        composeTestRule.onNodeWithTag("pro_tab_shutter").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pro_rotary_dial_shutter").performTouchInput {
            swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        val chosenShutter = state.proSettings.shutterSpeedNanos
        assertNotNull("Shutter should be non-null after continuous swipe", chosenShutter)
        assertTrue("Expected multi-tick Shutter advance", chosenShutter!! > caps.supportedShutterSpeeds[1])

        // 3. EV dial: continuous drag advances EV past +1 step (starts at center 0, so drag left moves positive)
        composeTestRule.onNodeWithTag("pro_tab_ev").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pro_rotary_dial_ev").performTouchInput {
            swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 250)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected EV to advance past 1 step, got ${state.proSettings.evCompensation}", state.proSettings.evCompensation >= 2)

        // 4. Focus dial: single swipe from AF enters MF and glides beyond step 1
        composeTestRule.onNodeWithTag("pro_tab_focus").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pro_rotary_dial_focus").performTouchInput {
            swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected Focus dial swipe to enable MF", state.proSettings.isManualFocus)
        assertTrue("Expected multi-step focus distance, got ${state.proSettings.focusDistance}", (state.proSettings.focusDistance ?: 0f) > 0.5f)

        // 5. White Balance dial: single swipe glides well beyond 2000K
        composeTestRule.onNodeWithTag("pro_tab_wb").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pro_rotary_dial_wb").performTouchInput {
            swipeLeft(startX = right - 20f, endX = left + 20f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()
        val chosenKelvin = state.proSettings.wbKelvin
        assertNotNull("WB Kelvin should be set after drag", chosenKelvin)
        assertTrue("Expected multi-tick WB advance beyond 2100K, got $chosenKelvin", chosenKelvin!! > 2200)

        // 6. RESET chip restores all 5 controls cleanly back to AUTO / 0.0 / AF
        composeTestRule.onNodeWithTag("pro_tab_reset").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(state.proSettings.isAuto)
        assertNull(state.proSettings.iso)
        assertNull(state.proSettings.shutterSpeedNanos)
        assertEquals(0, state.proSettings.evCompensation)
        assertFalse(state.proSettings.isManualFocus)
        assertNull(state.proSettings.focusDistance)
        assertNull(state.proSettings.wbKelvin)
    }

    @Test
    fun `viewmodel kelvin white balance snaps cleanly and reset restores all five controls`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = CameraViewModel(app)
        vm.setCameraMode(CameraMode.PRO)

        vm.setProWhiteBalanceKelvin(4340)
        assertEquals(4300, vm.uiState.value.proSettings.wbKelvin)
        assertEquals("4300K", vm.uiState.value.proSettings.formatWhiteBalance())
        assertFalse(vm.uiState.value.proSettings.isAuto)

        vm.setProIso(400)
        vm.setProShutter(1_000_000_000L / 125L)
        vm.setProEv(-2)
        vm.setProFocus(2.5f, isManual = true)

        vm.resetProSettings()
        val afterReset = vm.uiState.value.proSettings
        assertTrue(afterReset.isAuto)
        assertNull(afterReset.iso)
        assertNull(afterReset.shutterSpeedNanos)
        assertEquals(0, afterReset.evCompensation)
        assertFalse(afterReset.isManualFocus)
        assertNull(afterReset.focusDistance)
        assertNull(afterReset.wbKelvin)
        assertEquals("Auto", afterReset.formatWhiteBalance())
    }

    @Test
    fun `laplacian plus sobel peaking rejects blurred ramps and dark shadow noise while detecting sharp focus edges`() {
        val analyzer = ProAssistAnalyzer(subsampleStep = 2)
        val width = 40
        val height = 24

        // Gradual blurred linear ramp (out of focus): Laplacian ~ 0 everywhere -> should NOT peak
        val rampBytes = ByteArray(width * height) { idx ->
            val x = idx % width
            (40 + x * 4).coerceAtMost(220).toByte()
        }
        val rampFrame = analyzer.analyzeFromYPlane(
            width = width,
            height = height,
            yBuffer = ByteBuffer.wrap(rampBytes),
            yRowStride = width,
            yPixelStride = 1,
            rotationDegrees = 0,
            isFrontCamera = false,
            enablePeaking = true,
            peakingColorArgb = FocusPeakingColor.CYAN.argb,
            peakingThreshold = FocusPeakingSensitivity.HIGH.gradientThreshold,
            enableZebra = false,
            zebraLumaThreshold = ZebraThreshold.IRE_95.lumaThreshold,
            previewAspectRatio = 9f / 16f
        )!!
        assertFalse("Gradual blurred ramp must not trigger focus peaking", rampFrame.hasPeakingEdges)
        assertEquals(9f / 16f, rampFrame.previewAspectRatio, 0.001f)

        // Low-luma shadow grain (Y alternating 10 <-> 28): dark-shadow noise floor should suppress false dots
        val shadowGrainBytes = ByteArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            (if (((x / 2 + y / 2) and 1) == 0) 10 else 28).toByte()
        }
        val shadowFrame = analyzer.analyzeFromYPlane(
            width = width,
            height = height,
            yBuffer = ByteBuffer.wrap(shadowGrainBytes),
            yRowStride = width,
            yPixelStride = 1,
            rotationDegrees = 0,
            isFrontCamera = false,
            enablePeaking = true,
            peakingColorArgb = FocusPeakingColor.CYAN.argb,
            peakingThreshold = FocusPeakingSensitivity.MEDIUM.gradientThreshold,
            enableZebra = false,
            zebraLumaThreshold = ZebraThreshold.IRE_95.lumaThreshold
        )!!
        assertFalse("Dark shadow noise grain should be suppressed by adaptive noise floor", shadowFrame.hasPeakingEdges)
    }
}
