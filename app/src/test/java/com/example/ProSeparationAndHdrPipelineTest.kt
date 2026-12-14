package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CapturePriority
import com.example.model.MediaItem
import com.example.model.PhotoDetails
import com.example.model.PhotoResolution
import com.example.model.RawCaptureMode
import com.example.ui.components.CameraQuickSettingsDrawer
import com.example.ui.components.CameraSettingsDialog
import com.example.ui.components.CameraTopBar
import com.example.ui.components.PhotoPreviewDialog
import com.example.ui.components.ViewfinderOpticalSpecEngraving
import com.example.ui.components.computeStillCaptureMode
import com.example.util.HdrToneMapper
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProSeparationAndHdrPipelineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `Pro Mode TopBar shows ONLY RAW format pill and hides STANDARD HI-RES UHR and HDR`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PRO,
                capturePriority = CapturePriority.QUALITY,
                photoResolution = PhotoResolution.ULTRA_RES,
                isUhrSupportedOnCurrentLens = true,
                isHdrEnabled = true,
                isRawSupportedOnCurrentLens = true,
                rawCaptureMode = RawCaptureMode.JPEG_AND_DNG
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 400.dp, height = 160.dp)) {
                CameraTopBar(
                    uiState = state,
                    onCycleFlash = {},
                    onOpenSettings = {},
                    onCycleAspectRatio = {},
                    onToggleQuickSettings = {},
                    onToggleFilterSelector = {},
                    onCycleRawMode = {
                        state = state.copy(rawCaptureMode = RawCaptureMode.DNG_ONLY)
                    },
                    onToggleHdr = {
                        state = state.copy(isHdrEnabled = !state.isHdrEnabled)
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("raw_format_toggle_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("JPEG+RAW").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("top_capture_priority_badge").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("top_hdr_badge").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("HI-RES").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("STANDARD").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("UHR").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("HDR").fetchSemanticsNodes().isEmpty())

        composeTestRule.onNodeWithTag("raw_format_toggle_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("RAW").assertIsDisplayed()
    }

    @Test
    fun `QuickSettingsDrawer hides Priority and HDR in PRO mode and exposes both in PHOTO mode`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PRO,
                capturePriority = CapturePriority.QUALITY,
                isHdrEnabled = false
            )
        )

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 390.dp, height = 500.dp)) {
                CameraQuickSettingsDrawer(
                    uiState = state,
                    onSelectTimer = {},
                    onSelectGrid = {},
                    onToggleLevel = {},
                    onToggleShutterSound = {},
                    onSelectCapturePriority = { state = state.copy(capturePriority = it) },
                    onToggleHdr = { state = state.copy(isHdrEnabled = !state.isHdrEnabled) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // PRO mode: no PRIORITY row and no HDR quick chip
        assertTrue(composeTestRule.onAllNodesWithText("PRIORITY").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("priority_option_latency").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("priority_option_quality").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("quick_settings_hdr_toggle").fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithTag("toggle_level_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_sound_button").assertIsDisplayed()

        // Switch to PHOTO mode: PRIORITY and HDR quick chip appear & work
        state = state.copy(cameraMode = CameraMode.PHOTO)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("PRIORITY").assertIsDisplayed()
        composeTestRule.onNodeWithTag("priority_option_latency").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_settings_hdr_toggle").assertIsDisplayed()

        composeTestRule.onNodeWithTag("quick_settings_hdr_toggle").performClick()
        composeTestRule.waitForIdle()
        assertTrue(state.isHdrEnabled)
    }

    @Test
    fun `ViewfinderOpticalSpecEngraving hides HI-RES UHR and HDR in PRO mode`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PRO,
                capturePriority = CapturePriority.QUALITY,
                photoResolution = PhotoResolution.ULTRA_RES,
                isUhrSupportedOnCurrentLens = true,
                isHdrEnabled = true
            )
        )

        composeTestRule.setContent {
            ViewfinderOpticalSpecEngraving(uiState = state)
        }
        composeTestRule.waitForIdle()

        assertTrue(composeTestRule.onAllNodesWithText("HI-RES", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("UHR", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("HDR", substring = true).fetchSemanticsNodes().isEmpty())

        state = state.copy(
            cameraMode = CameraMode.PHOTO,
            photoResolution = PhotoResolution.HIGH_12MP,
            capturePriority = CapturePriority.QUALITY,
            isHdrEnabled = false
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("HI-RES", substring = true).assertExists()

        state = state.copy(
            capturePriority = CapturePriority.LATENCY,
            isHdrEnabled = true
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("HDR", substring = true).assertExists()
    }

    @Test
    fun `CameraSettingsDialog hides HDR and Capture Priority outside PHOTO mode`() {
        var state by mutableStateOf(CameraUiState(cameraMode = CameraMode.PRO))

        composeTestRule.setContent {
            CameraSettingsDialog(
                uiState = state,
                onDismiss = {},
                onToggleHistogram = {},
                onToggleLevel = {},
                onSelectGrid = {},
                onToggleShutterSound = {},
                onSelectTimer = {},
                onSelectAspectRatio = {},
                onSelectPhotoResolution = {},
                onSelectCapturePriority = {},
                onSelectRawCaptureMode = {},
                onToggleHdr = {},
                onToggleWatermark = {},
                onSelectVideoQuality = {},
                onSelectVideoCodec = {},
                onSelectVideoFps = {},
                onToggleVideoStabilization = {},
                onToggleAudio = {},
                onToggleSelfieMirror = {},
                onToggleSaveLocation = {},
                onToggleHapticFeedback = {},
                onToggleKeepScreenAwake = {},
                onSelectVolumeKeyAction = {},
                onVersionTapped = {}
            )
        }
        composeTestRule.waitForIdle()

        val listNode = composeTestRule.onNodeWithTag("settings_lazy_column")
        assertTrue(composeTestRule.onAllNodesWithText("HDR").fetchSemanticsNodes().isEmpty())

        listNode.performScrollToNode(hasTestTag("settings_advanced_accordion_header"))
        composeTestRule.onNodeWithText("7 ITEMS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_advanced_accordion_header").performClick()
        composeTestRule.waitForIdle()

        assertTrue(composeTestRule.onAllNodesWithText("Capture Priority").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `computeStillCaptureMode forces MINIMIZE_LATENCY in PRO mode regardless of CapturePriority`() {
        val proModeWithQuality = computeStillCaptureMode(
            capturePriority = CapturePriority.QUALITY,
            isSportsMode = false,
            isNightMode = false,
            isHdrEnabled = false,
            isFlashOff = true,
            isZslSupported = false,
            isProMode = true
        )
        assertEquals(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY, proModeWithQuality)

        val photoModeWithQuality = computeStillCaptureMode(
            capturePriority = CapturePriority.QUALITY,
            isSportsMode = false,
            isNightMode = false,
            isHdrEnabled = false,
            isFlashOff = true,
            isZslSupported = false,
            isProMode = false
        )
        assertEquals(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY, photoModeWithQuality)
    }

    @Test
    fun `CameraViewModel restricts HDR strictly to PHOTO mode and restores preference on return`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = CameraViewModel(app)

        vm.setCameraMode(CameraMode.PHOTO)
        if (!vm.uiState.value.isHdrEnabled) {
            vm.toggleHdr()
        }
        assertTrue(vm.uiState.value.isHdrEnabled)

        val nonPhotoModes = listOf(
            CameraMode.PRO,
            CameraMode.PORTRAIT,
            CameraMode.NIGHT,
            CameraMode.VIDEO,
            CameraMode.SPORTS,
            CameraMode.PANORAMA,
            CameraMode.TIMELAPSE,
            CameraMode.SLOW_MOTION,
            CameraMode.DUAL_PHOTO,
            CameraMode.DUAL_VIDEO,
            CameraMode.SPOT_COLOR_PHOTO,
            CameraMode.SPOT_COLOR_VIDEO
        )
        for (mode in nonPhotoModes) {
            vm.setCameraMode(mode)
            assertFalse("HDR should be forced OFF in $mode", vm.uiState.value.isHdrEnabled)
            vm.toggleHdr()
            assertFalse("toggleHdr should be ignored in $mode", vm.uiState.value.isHdrEnabled)
        }

        vm.setCameraMode(CameraMode.PHOTO)
        assertTrue("HDR should restore saved PHOTO preference", vm.uiState.value.isHdrEnabled)
    }

    @Test
    fun `CameraTopBar hides HDR toggle outside PHOTO mode`() {
        var mode by mutableStateOf(CameraMode.PHOTO)

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 400.dp, height = 160.dp)) {
                CameraTopBar(
                    uiState = CameraUiState(
                        cameraMode = mode,
                        isHdrEnabled = (mode == CameraMode.PHOTO)
                    ),
                    onCycleFlash = {},
                    onOpenSettings = {},
                    onCycleAspectRatio = {},
                    onToggleQuickSettings = {},
                    onToggleFilterSelector = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("top_hdr_badge").assertIsDisplayed()

        for (otherMode in listOf(
            CameraMode.PRO,
            CameraMode.PORTRAIT,
            CameraMode.NIGHT,
            CameraMode.VIDEO,
            CameraMode.SPORTS,
            CameraMode.PANORAMA,
            CameraMode.TIMELAPSE,
            CameraMode.SLOW_MOTION,
            CameraMode.DUAL_PHOTO,
            CameraMode.SPOT_COLOR_PHOTO
        )) {
            mode = otherMode
            composeTestRule.waitForIdle()
            assertTrue(
                "top_hdr_badge must be hidden in $otherMode",
                composeTestRule.onAllNodesWithTag("top_hdr_badge").fetchSemanticsNodes().isEmpty()
            )
        }
    }

    @Test
    fun `HdrToneMapper lifts shadows compresses highlights and builds _HDR filenames`() {
        val liftedShadow = HdrToneMapper.toneMapPixelLuminance(luma = 0.08f, localLuma = 0.10f)
        assertTrue("Shadow pixel should be lifted ($liftedShadow)", liftedShadow > 0.12f)

        val compressedHighlight = HdrToneMapper.toneMapPixelLuminance(luma = 0.96f, localLuma = 0.94f)
        assertTrue("Highlight pixel should be compressed ($compressedHighlight)", compressedHighlight < 0.96f && compressedHighlight > 0.75f)

        // Full bitmap pass verification
        val src = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val color = if (x < 16) Color.rgb(18, 20, 24) else Color.rgb(245, 244, 240)
                    setPixel(x, y, color)
                }
            }
        }
        val mapped = HdrToneMapper.applyHdrToneMapping(src, recycleSource = true)
        assertEquals(32, mapped.width)
        assertEquals(32, mapped.height)
        assertTrue(Color.red(mapped.getPixel(4, 16)) > 24)
        assertTrue(Color.red(mapped.getPixel(28, 16)) < 245)
        mapped.recycle()

        assertEquals(
            "StuDO_20261214_010000_HDR.jpg",
            HdrToneMapper.buildHdrPhotoDisplayName("StuDO_", "20261214_010000", isHdrActive = true)
        )
        assertEquals(
            "StuDO_20261214_010000.jpg",
            HdrToneMapper.buildHdrPhotoDisplayName("StuDO_", "20261214_010000", isHdrActive = false)
        )
    }

    @Test
    fun `PhotoPreviewDialog shows HDR badge for _HDR photos without compact capsule overlap`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val hdrFile = File(app.cacheDir, "StuDO_20261214_010000_HDR.jpg").apply {
            writeBytes(ByteArray(128) { 1 })
        }
        val stdFile = File(app.cacheDir, "StuDO_20261214_010001.jpg").apply {
            writeBytes(ByteArray(128) { 1 })
        }
        val hdrVideoFile = File(app.cacheDir, "StuDO_VID_20261214_010002_HDR.mp4").apply {
            writeBytes(ByteArray(128) { 1 })
        }

        val items = listOf(
            MediaItem(
                id = 1L,
                uri = Uri.fromFile(hdrFile),
                isVideo = false,
                displayName = hdrFile.name,
                dateAdded = 1_760_000_000L,
                mimeType = "image/jpeg",
                sizeBytes = 128L,
                width = 320,
                height = 240,
                durationMs = 0L
            ),
            MediaItem(
                id = 2L,
                uri = Uri.fromFile(stdFile),
                isVideo = false,
                displayName = stdFile.name,
                dateAdded = 1_760_000_001L,
                mimeType = "image/jpeg",
                sizeBytes = 128L,
                width = 320,
                height = 240,
                durationMs = 0L
            ),
            MediaItem(
                id = 3L,
                uri = Uri.fromFile(hdrVideoFile),
                isVideo = true,
                displayName = hdrVideoFile.name,
                dateAdded = 1_760_000_002L,
                mimeType = "video/mp4",
                sizeBytes = 128L,
                width = 320,
                height = 240,
                durationMs = 1500L
            )
        )

        var currentIndex by mutableStateOf(0)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 360.dp, height = 780.dp)) {
                    PhotoPreviewDialog(
                        items = items,
                        currentIndex = currentIndex,
                        onIndexChange = { currentIndex = it },
                        onDismiss = {},
                        onDelete = {},
                        onGetDetails = {
                            PhotoDetails(it.uri, it.displayName, "Recent", "320 × 240", "1 KB", "", it.mimeType)
                        },
                        onEditPhoto = {},
                        onEditWatermark = {},
                        binCount = 1,
                        onOpenRecycleBin = {}
                    )
                }
            }
            composeTestRule.waitForIdle()

            // Index 0: _HDR photo -> HDR badge visible & non-overlapping on 360dp
            composeTestRule.onNodeWithTag("preview_hdr_badge").assertIsDisplayed()
            val toolbar = composeTestRule.onNodeWithTag("preview_top_toolbar").fetchSemanticsNode().boundsInRoot
            val left = composeTestRule.onNodeWithTag("preview_top_left_capsule").fetchSemanticsNode().boundsInRoot
            val right = composeTestRule.onNodeWithTag("preview_top_right_capsule").fetchSemanticsNode().boundsInRoot
            assertTrue("Left capsule (${left.right}) overlapped right (${right.left})", left.right <= right.left + 0.5f)
            assertTrue("Right capsule (${right.right}) clipped toolbar (${toolbar.right})", right.right <= toolbar.right + 0.5f)

            // Index 1: Standard photo -> no HDR badge
            currentIndex = 1
            composeTestRule.waitForIdle()
            assertTrue(composeTestRule.onAllNodesWithTag("preview_hdr_badge").fetchSemanticsNodes().isEmpty())

            // Index 2: Video even with _HDR in name -> no photo HDR badge
            currentIndex = 2
            composeTestRule.waitForIdle()
            assertTrue(composeTestRule.onAllNodesWithTag("preview_hdr_badge").fetchSemanticsNodes().isEmpty())
        } finally {
            hdrFile.delete()
            stdFile.delete()
            hdrVideoFile.delete()
        }
    }
}
