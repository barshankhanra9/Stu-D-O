package com.example

import android.graphics.Bitmap
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.example.model.CameraUiState
import com.example.model.CapturePriority
import com.example.model.GridOption
import com.example.model.OemEnhancementMode
import com.example.model.PhotoResolution
import com.example.model.RawCaptureMode
import com.example.model.VideoCodecOption
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.ui.components.CameraSettingsDialog
import com.example.ui.components.SettingsInfoTopic
import com.example.ui.components.WatermarkPreviewCache
import com.example.util.WatermarkPainter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class SettingsLiquidGlassOverhaulTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        WatermarkPreviewCache.clear()
        WatermarkPainter.clearSampleCache()
    }

    private fun baseState(): CameraUiState = CameraUiState(
        isSettingsOpen = true,
        isRawSupportedOnCurrentLens = true,
        isUhrSupportedOnCurrentLens = false,
        isVideoStabilizationSupported = true,
        actualConfiguredResolution = Size(4080, 3072),
        supportedVideoQualities = listOf(
            VideoQualityOption.QUALITY_1080P,
            VideoQualityOption.QUALITY_720P,
            VideoQualityOption.QUALITY_480P
        ),
        supportedVideoFps = listOf(
            VideoFpsOption.FPS_AUTO,
            VideoFpsOption.FPS_24,
            VideoFpsOption.FPS_30
        ),
        supportedVideoCodecs = listOf(VideoCodecOption.HEVC, VideoCodecOption.H264),
        binCount = 9
    )

    @Test
    fun `settings organizes controls into 4 main categories and collapsed advanced accordion that expands all 8 items`() {
        var state by mutableStateOf(baseState())
        var versionTaps by mutableIntStateOf(0)
        var openBinCount by mutableIntStateOf(0)

        composeTestRule.setContent {
            CameraSettingsDialog(
                uiState = state,
                onDismiss = {},
                onToggleHistogram = { state = state.copy(isHistogramEnabled = !state.isHistogramEnabled) },
                onToggleLevel = { state = state.copy(isLevelIndicatorEnabled = !state.isLevelIndicatorEnabled) },
                onSelectGrid = { state = state.copy(selectedGrid = it) },
                onToggleShutterSound = { state = state.copy(isShutterSoundEnabled = !state.isShutterSoundEnabled) },
                onSelectTimer = { state = state.copy(selectedTimer = it) },
                onSelectAspectRatio = { state = state.copy(aspectRatio = it) },
                onSelectPhotoResolution = { state = state.copy(photoResolution = it) },
                onSelectCapturePriority = { state = state.copy(capturePriority = it) },
                onSelectRawCaptureMode = { state = state.copy(rawCaptureMode = it) },
                onToggleHdr = { state = state.copy(isHdrEnabled = !state.isHdrEnabled) },
                onToggleWatermark = {},
                onSelectVideoQuality = { state = state.copy(videoQuality = it) },
                onSelectVideoCodec = { state = state.copy(videoCodec = it) },
                onSelectVideoFps = { state = state.copy(videoFps = it) },
                onToggleVideoStabilization = {},
                onToggleAudio = {},
                onToggleSelfieMirror = {},
                onToggleSaveLocation = { state = state.copy(isSaveLocationEnabled = it) },
                onToggleHapticFeedback = { state = state.copy(isHapticFeedbackEnabled = !state.isHapticFeedbackEnabled) },
                onToggleKeepScreenAwake = { state = state.copy(isKeepScreenAwakeEnabled = !state.isKeepScreenAwakeEnabled) },
                onSelectVolumeKeyAction = { state = state.copy(volumeKeyAction = it) },
                onSelectOemEnhancementMode = { state = state.copy(oemEnhancementMode = it) },
                onOpenRecycleBin = { openBinCount++ },
                onToggleStuDOBin = { state = state.copy(isStuDOBinEnabled = !state.isStuDOBinEnabled) },
                onVersionTapped = { versionTaps++ }
            )
        }

        val listNode = composeTestRule.onNodeWithTag("settings_lazy_column")

        // Sticky compact header (with Bin shortcut) and 4 main categories are present
        composeTestRule.onNodeWithText("SETTINGS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_header_bin_button").assertIsDisplayed().performClick()
        assertEquals(1, openBinCount)
        composeTestRule.onNodeWithText("PHOTO").assertIsDisplayed()

        listNode.performScrollToNode(hasText("VIDEO"))
        composeTestRule.onNodeWithText("VIDEO").assertIsDisplayed()

        listNode.performScrollToNode(hasText("VIEWFINDER & TOOLS"))
        composeTestRule.onNodeWithText("VIEWFINDER & TOOLS").assertIsDisplayed()

        listNode.performScrollToNode(hasText("GENERAL & STORAGE"))
        composeTestRule.onNodeWithText("GENERAL & STORAGE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_recycle_bin").assertIsDisplayed()
        composeTestRule.onNodeWithText("ON").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_recycle_bin").performClick()
        assertEquals(false, state.isStuDOBinEnabled)
        composeTestRule.onNodeWithText("OFF").assertIsDisplayed()

        // Advanced Settings accordion starts collapsed with 8 ITEMS badge
        listNode.performScrollToNode(hasTestTag("settings_advanced_accordion_header"))
        composeTestRule.onNodeWithText("ADVANCED SETTINGS").assertIsDisplayed()
        composeTestRule.onNodeWithText("8 ITEMS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_advanced_accordion_content").assertDoesNotExist()
        composeTestRule.onNodeWithText("STU•D•O Pro Camera").assertDoesNotExist()

        // Expanding reveals all 8 advanced items including Capture Priority, Stream readout, Engine, Codec, Toggles, About
        composeTestRule.onNodeWithTag("settings_advanced_accordion_header").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("HIDE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_advanced_accordion_content").assertExists()

        composeTestRule.onNodeWithTag("settings_active_stream_readout").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("4080 × 3072").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_priority_latency").performScrollTo().performClick()
        assertEquals(CapturePriority.LATENCY, state.capturePriority)

        composeTestRule.onNodeWithTag("settings_oem_mode_universal_only").performScrollTo().performClick()
        assertEquals(OemEnhancementMode.UNIVERSAL_ONLY, state.oemEnhancementMode)

        composeTestRule.onNodeWithTag("settings_toggle_video_codec").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_histogram").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_save_location").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_screen_awake").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_haptics").performScrollTo().performClick()
        assertEquals(false, state.isHapticFeedbackEnabled)

        composeTestRule.onNodeWithText("STU•D•O Pro Camera").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("v2.0 Pro").assertIsDisplayed()
        repeat(5) {
            composeTestRule.onNodeWithText("STU•D•O Pro Camera").performClick()
        }
        assertEquals(5, versionTaps)
    }

    @Test
    fun `compact segmented resolution, file format, horizontal framing grid, and info modal work cleanly`() {
        var state by mutableStateOf(baseState())

        composeTestRule.setContent {
            CameraSettingsDialog(
                uiState = state,
                onDismiss = {},
                onToggleHistogram = {},
                onToggleLevel = {},
                onSelectGrid = { state = state.copy(selectedGrid = it) },
                onToggleShutterSound = {},
                onSelectTimer = {},
                onSelectAspectRatio = {},
                onSelectPhotoResolution = { state = state.copy(photoResolution = it) },
                onSelectRawCaptureMode = { state = state.copy(rawCaptureMode = it) },
                onToggleHdr = {},
                onToggleWatermark = {},
                onSelectVideoQuality = {},
                onSelectVideoCodec = {},
                onToggleSelfieMirror = {},
                onToggleSaveLocation = {},
                onToggleHapticFeedback = {},
                onToggleKeepScreenAwake = {},
                onSelectVolumeKeyAction = {},
                onVersionTapped = {}
            )
        }

        // Compact 3-segment Photo Resolution pills
        composeTestRule.onNodeWithText("Full 12.5MP").assertIsDisplayed()
        composeTestRule.onNodeWithText("High 9.4MP").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Standard 2.4MP").assertIsDisplayed()
        assertEquals(PhotoResolution.HIGH_12MP, state.photoResolution)

        // File Format compact pills (JPEG | JPEG+RAW | RAW)
        composeTestRule.onNodeWithText("JPEG").assertIsDisplayed()
        composeTestRule.onNodeWithText("JPEG+RAW").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("RAW").assertIsDisplayed()
        assertEquals(RawCaptureMode.JPEG_AND_DNG, state.rawCaptureMode)

        // Long-pressing any setting title opens floating Liquid Glass modal without (i) buttons cluttering cards
        composeTestRule.onNodeWithTag("settings_info_sheet").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_title_${SettingsInfoTopic.FILE_FORMAT.name.lowercase()}")
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_info_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("RAW_SENSOR DNG").assertIsDisplayed()
        composeTestRule.onNodeWithText(SettingsInfoTopic.FILE_FORMAT.explanation).assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_info_sheet_close").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_info_sheet").assertDoesNotExist()

        // Footer tip caption is rendered cleanly at bottom of Settings
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_long_press_tip"))
        composeTestRule.onNodeWithTag("settings_long_press_tip").assertIsDisplayed()

        // Horizontal scrollable Framing Grid preview row
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_grid_horizontal_row"))
        composeTestRule.onNodeWithTag("settings_grid_horizontal_row").assertIsDisplayed()
        GridOption.entries.forEach { option ->
            composeTestRule.onNodeWithTag("settings_grid_option_${option.name.lowercase()}")
                .performScrollTo()
                .performClick()
            assertEquals(option, state.selectedGrid)
        }
    }

    @Test
    fun `static snapshot backdrop blurs once off-thread and renders behind settings list`() {
        val snapshot = Bitmap.createBitmap(135, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF3A5A78.toInt())
        }

        composeTestRule.setContent {
            CameraSettingsDialog(
                uiState = baseState(),
                onDismiss = {},
                onToggleHistogram = {},
                onToggleLevel = {},
                onSelectGrid = {},
                onToggleShutterSound = {},
                onSelectTimer = {},
                onSelectAspectRatio = {},
                onSelectPhotoResolution = {},
                onSelectRawCaptureMode = {},
                onToggleHdr = {},
                onToggleWatermark = {},
                onSelectVideoQuality = {},
                onSelectVideoCodec = {},
                onToggleSelfieMirror = {},
                onToggleSaveLocation = {},
                onToggleHapticFeedback = {},
                onToggleKeepScreenAwake = {},
                onSelectVolumeKeyAction = {},
                onVersionTapped = {},
                backdropSnapshot = snapshot
            )
        }

        composeTestRule.waitUntil(timeoutMillis = 5000L) {
            try {
                composeTestRule.onNodeWithTag("settings_static_blurred_backdrop").assertExists()
                true
            } catch (_: AssertionError) {
                false
            }
        }
        composeTestRule.onNodeWithTag("settings_static_blurred_backdrop").assertIsDisplayed()
        assertTrue(!snapshot.isRecycled)
    }
}
