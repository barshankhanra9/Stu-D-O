package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.net.Uri
import android.util.Size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.CameraPreferencesRepository
import com.example.data.MediaCaptureManager
import com.example.mode.SportsBurstProcessor
import com.example.mode.SportsFrameRingBuffer
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.MediaItem
import com.example.model.PhotoDetails
import com.example.ui.components.CameraSettingsDialog
import com.example.ui.components.CameraTopBar
import com.example.ui.components.PhotoPreviewDialog
import com.example.ui.components.SettingsInfoTopic
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class StuDOUpgradesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createTempJpeg(name: String, width: Int = 256, height: Int = 192): File {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val file = File(app.cacheDir, "$name.jpg")
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun `CameraTopBar hides HDR badge in PHOTO mode when OFF and reveals it when ON`() {
        var isHdrOn by mutableStateOf(false)

        composeTestRule.setContent {
            CameraTopBar(
                uiState = CameraUiState(
                    cameraMode = CameraMode.PHOTO,
                    isHdrEnabled = isHdrOn
                ),
                onCycleFlash = {},
                onOpenSettings = {},
                onCycleAspectRatio = {},
                onToggleQuickSettings = {},
                onToggleFilterSelector = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_brand_text").assertIsDisplayed()
        assertTrue(
            "top_hdr_badge must be hidden in PHOTO mode when HDR is OFF",
            composeTestRule.onAllNodesWithTag("top_hdr_badge").fetchSemanticsNodes().isEmpty()
        )

        isHdrOn = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("top_hdr_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("HDR").assertIsDisplayed()
    }

    @Test
    fun `SportsFrameRingBuffer and SportsBurstProcessor handle 12_5MP 4080x3072 NV21 packing accurately and fast`() {
        val w = 4080
        val h = 3072
        val ySize = w * h
        val uvSize = (w * h) / 2
        val yDirect = java.nio.ByteBuffer.allocateDirect(ySize).apply {
            val arr = ByteArray(ySize) { idx -> (idx % 251).toByte() }
            put(arr)
            rewind()
        }
        // Interleaved NV21 V/U planes (pixelStride = 2, rowStride = w)
        val vuBacking = ByteArray(uvSize) { idx -> if (idx % 2 == 0) 0x84.toByte() else 0x7A.toByte() }
        val vDirect = java.nio.ByteBuffer.allocateDirect(uvSize).apply {
            put(vuBacking)
            rewind()
        }
        val uDirect = java.nio.ByteBuffer.allocateDirect(uvSize).apply {
            put(vuBacking, 1, uvSize - 1)
            put(0x7A.toByte())
            rewind()
        }
        val ringBuffer = SportsFrameRingBuffer(maxRingFrames = 4)

        // Warm up once so ring buffer pool holds pre-allocated 12.5MP slot (as during live streaming)
        ringBuffer.offerRawYuvBuffers(
            width = w,
            height = h,
            rotationDegrees = 0,
            isFrontCamera = false,
            timestampNs = 100_000_000L,
            nowElapsedMs = 900L,
            yBuffer = yDirect,
            yRowStride = w,
            yPixelStride = 1,
            uBuffer = uDirect,
            uRowStride = w,
            uPixelStride = 2,
            vBuffer = vDirect,
            vRowStride = w,
            vPixelStride = 2
        )
        ringBuffer.grabLatestFrame()?.let { ringBuffer.release(it) }

        ringBuffer.offerRawYuvBuffers(
            width = w,
            height = h,
            rotationDegrees = 0,
            isFrontCamera = false,
            timestampNs = 110_000_000L,
            nowElapsedMs = 933L,
            yBuffer = yDirect,
            yRowStride = w,
            yPixelStride = 1,
            uBuffer = uDirect,
            uRowStride = w,
            uPixelStride = 2,
            vBuffer = vDirect,
            vRowStride = w,
            vPixelStride = 2
        )
        ringBuffer.offerRawYuvBuffers(
            width = w,
            height = h,
            rotationDegrees = 0,
            isFrontCamera = false,
            timestampNs = 123_456_789L,
            nowElapsedMs = 1000L,
            yBuffer = yDirect,
            yRowStride = w,
            yPixelStride = 1,
            uBuffer = uDirect,
            uRowStride = w,
            uPixelStride = 2,
            vBuffer = vDirect,
            vRowStride = w,
            vPixelStride = 2
        )
        // Return warm snapshot to pool after steady-state offers (matching continuous streaming reuse)
        ringBuffer.grabLatestFrame()?.let { ringBuffer.release(it) }
        val grabStartNs = System.nanoTime()
        val grabbed = ringBuffer.grabLatestFrame()
        val grabElapsedMs = (System.nanoTime() - grabStartNs) / 1_000_000.0
        assertNotNull(grabbed)
        grabbed!!
        assertEquals(w, grabbed.width)
        assertEquals(h, grabbed.height)
        assertTrue(grabbed.hasPackedNv21Uv)
        assertTrue("12.5MP single-tap grabLatestFrame() must stay under 30ms (was ${grabElapsedMs}ms)", grabElapsedMs < 30.0)

        val nv21 = SportsBurstProcessor.packYuvToNv21(grabbed, w, h)
        assertEquals(ySize + uvSize, nv21.size)
        // Verify NV21 Y and interleaved VU header bytes match
        assertEquals(0.toByte(), nv21[0])
        assertEquals(1.toByte(), nv21[1])
        assertEquals(0x84.toByte(), nv21[ySize])
        assertEquals(0x7A.toByte(), nv21[ySize + 1])

        // Also test planar U/V path via offerPackedFrame parity at 4K 16:9 (3840x2160)
        val w4k = 3840
        val h4k = 2160
        val chromaLen = (w4k / 2) * (h4k / 2)
        val uBytes = ByteArray(chromaLen) { 0x66.toByte() }
        val vBytes = ByteArray(chromaLen) { 0x99.toByte() }
        val y4k = ByteArray(w4k * h4k) { 0x50.toByte() }
        ringBuffer.offerPackedFrame(
            width = w4k,
            height = h4k,
            rotationDegrees = 0,
            isFrontCamera = false,
            timestampNs = 223_456_789L,
            nowElapsedMs = 2000L,
            yData = y4k,
            uData = uBytes,
            vData = vBytes
        )
        val grabbed4k = ringBuffer.grabLatestFrame()!!
        val nv214k = SportsBurstProcessor.packYuvToNv21(grabbed4k, w4k, h4k)
        assertEquals((w4k * h4k * 3) / 2, nv214k.size)
        assertEquals(0x99.toByte(), nv214k[w4k * h4k])
        assertEquals(0x66.toByte(), nv214k[w4k * h4k + 1])

        // Verify YuvImage wraps packed 4K & 12.5MP NV21 buffers with expected dimensions and chroma layout
        val yuv12Mp = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        assertEquals(ImageFormat.NV21, yuv12Mp.yuvFormat)
        assertEquals(w, yuv12Mp.width)
        assertEquals(h, yuv12Mp.height)
        assertEquals(0x84.toByte(), nv21[ySize + uvSize - 2])
        assertEquals(0x7A.toByte(), nv21[ySize + uvSize - 1])

        val yuv4k = YuvImage(nv214k, ImageFormat.NV21, w4k, h4k, null)
        assertEquals(w4k, yuv4k.width)
        assertEquals(h4k, yuv4k.height)
        assertEquals(0x99.toByte(), nv214k[w4k * h4k + (w4k * h4k / 2) - 2])
        assertEquals(0x66.toByte(), nv214k[w4k * h4k + (w4k * h4k / 2) - 1])

        ringBuffer.release(grabbed)
        ringBuffer.release(grabbed4k)
    }

    @Test
    fun `StuDO Bin toggle defaults to ON, persists, and deletes permanently when turned OFF`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("studo_camera_preferences", Context.MODE_PRIVATE).edit().clear().commit()

        val prefsRepo = CameraPreferencesRepository(app)
        assertTrue("StuDO Bin must default to ON", prefsRepo.isStuDOBinEnabled())

        val vm = CameraViewModel(app)
        assertTrue(vm.uiState.value.isStuDOBinEnabled)

        vm.toggleStuDOBinEnabled()
        assertFalse(vm.uiState.value.isStuDOBinEnabled)
        assertFalse(prefsRepo.isStuDOBinEnabled())

        val tempPhoto = createTempJpeg("perm_delete_test")
        assertTrue(tempPhoto.exists())
        val item = MediaItem(
            id = 901L,
            uri = Uri.fromFile(tempPhoto),
            isVideo = false,
            displayName = tempPhoto.name,
            dateAdded = 1_760_000_000L,
            mimeType = "image/jpeg",
            sizeBytes = tempPhoto.length(),
            width = 256,
            height = 192
        )
        val captureMgr = MediaCaptureManager(app)
        vm.deleteGalleryItem(captureMgr, item)

        // Wait briefly for IO coroutine to complete permanent deletion
        val deadline = System.currentTimeMillis() + 3000L
        while (tempPhoto.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25L)
        }
        assertFalse("File must be permanently deleted immediately when StuDO Bin is OFF", tempPhoto.exists())
        assertEquals(0, vm.uiState.value.binCount)
    }

    @Test
    fun `PhotoPreviewDialog shows permanent delete dialog when Bin OFF, distinct Bin badge, mode badges, and tap-to-hide HUD`() {
        val hdrFile = createTempJpeg("StuDO_20261214_010000_HDR")
        val rawFile = createTempJpeg("StuDO_RAW_20261214_010001")
        val nightFile = createTempJpeg("StuDO_20261214_010002_NIGHT")
        val portraitFile = createTempJpeg("StuDO_PORTRAIT_20261214_010003")
        val sportsFile = createTempJpeg("StuDO_20261214_010004_BURST01")

        val items = listOf(
            MediaItem(1L, Uri.fromFile(hdrFile), false, hdrFile.name, 100L, "image/jpeg", hdrFile.length(), 256, 192),
            MediaItem(2L, Uri.fromFile(rawFile), false, "StuDO_20261214_010001.dng", 101L, "image/x-adobe-dng", rawFile.length(), 256, 192),
            MediaItem(3L, Uri.fromFile(nightFile), false, nightFile.name, 102L, "image/jpeg", nightFile.length(), 256, 192),
            MediaItem(4L, Uri.fromFile(portraitFile), false, portraitFile.name, 103L, "image/jpeg", portraitFile.length(), 256, 192),
            MediaItem(5L, Uri.fromFile(sportsFile), false, sportsFile.name, 104L, "image/jpeg", sportsFile.length(), 256, 192)
        )

        var currentIndex by mutableIntStateOf(0)
        var isBinEnabled by mutableStateOf(false)
        var deletedCount by mutableIntStateOf(0)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 360.dp, height = 780.dp)) {
                    PhotoPreviewDialog(
                        items = items,
                        currentIndex = currentIndex,
                        onIndexChange = { currentIndex = it },
                        onDismiss = {},
                        onDelete = { deletedCount++ },
                        onGetDetails = {
                            PhotoDetails(it.uri, it.displayName, "Recent", "256 × 192", "8 KB", "", it.mimeType)
                        },
                        onEditPhoto = {},
                        onEditWatermark = {},
                        binCount = 4,
                        isStuDOBinEnabled = isBinEnabled
                    )
                }
            }
            composeTestRule.waitForIdle()

            // Verify merged Trash/Bin icon + count badge & HDR badge at 360dp with zero overlap
            composeTestRule.onNodeWithTag("preview_delete_button").assertIsDisplayed()
            composeTestRule.onNodeWithTag("gallery_bin_badge", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("4", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithTag("preview_hdr_badge").assertIsDisplayed()

            val badgeChecks = listOf(
                1 to "preview_raw_badge",
                2 to "preview_night_badge",
                3 to "preview_portrait_badge",
                4 to "preview_sports_badge"
            )
            for ((idx, tag) in badgeChecks) {
                currentIndex = idx
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
                val left = composeTestRule.onNodeWithTag("preview_top_left_capsule").fetchSemanticsNode().boundsInRoot
                val right = composeTestRule.onNodeWithTag("preview_top_right_capsule").fetchSemanticsNode().boundsInRoot
                assertTrue("Left capsule overlapped right at idx $idx", left.right <= right.left + 0.5f)
            }

            // Verify permanent deletion dialog when StuDO Bin is OFF
            composeTestRule.onNodeWithTag("preview_delete_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("Permanently Delete?").assertIsDisplayed()
            composeTestRule.onNodeWithText("Delete").performClick()
            composeTestRule.waitForIdle()
            assertEquals(1, deletedCount)

            // Double-tap zoom should NOT hide the HUD
            composeTestRule.onNodeWithTag("preview_zoomable_photo").performTouchInput {
                doubleClick(Offset(center.x, center.y))
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_top_toolbar").assertIsDisplayed()
            // Double-tap back to 1.0x
            composeTestRule.onNodeWithTag("preview_zoomable_photo").performTouchInput {
                doubleClick(Offset(center.x, center.y))
            }
            composeTestRule.waitForIdle()

            // Single-tap toggles HUD hidden -> wait past doubleTapTimeoutMillis (300ms)
            composeTestRule.onNodeWithTag("preview_zoomable_photo").performTouchInput {
                click(Offset(center.x, center.y))
            }
            composeTestRule.mainClock.advanceTimeBy(450L)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_top_toolbar").assertDoesNotExist()
            composeTestRule.onNodeWithTag("gallery_filmstrip_container").assertDoesNotExist()

            // Single-tap again restores HUD
            composeTestRule.onNodeWithTag("preview_zoomable_photo").performTouchInput {
                click(Offset(center.x, center.y))
            }
            composeTestRule.mainClock.advanceTimeBy(450L)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_top_toolbar").assertIsDisplayed()
            composeTestRule.onNodeWithTag("gallery_filmstrip_container").assertIsDisplayed()
        } finally {
            hdrFile.delete()
            rawFile.delete()
            nightFile.delete()
            portraitFile.delete()
            sportsFile.delete()
        }
    }

    @Test
    fun `SettingsInfoTopic STUDO_BIN modal displays recovery and immediate permanent deletion explanation`() {
        composeTestRule.setContent {
            CameraSettingsDialog(
                uiState = CameraUiState(isSettingsOpen = true, binCount = 3, isStuDOBinEnabled = true),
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
                onVersionTapped = {}
            )
        }
        composeTestRule.onNodeWithTag("settings_header_bin_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_header_bin_badge", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_title_studo_bin"))
        composeTestRule.onNodeWithTag("settings_title_studo_bin").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(SettingsInfoTopic.STUDO_BIN.explanation).assertIsDisplayed()
    }
}
