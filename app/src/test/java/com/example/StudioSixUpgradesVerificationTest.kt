package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.RecycleBinManager
import com.example.editor.AdjustmentCategory
import com.example.editor.AdjustmentTool
import com.example.editor.EditorDraftManager
import com.example.editor.EditorTab
import com.example.editor.PhotoAdjustmentState
import com.example.editor.PhotoEditSnapshot
import com.example.editor.PhotoEditorProxyPipeline
import com.example.editor.PhotoEditorScreen
import com.example.editor.PhotoFilterType
import com.example.editor.PhotoProcessingEngine
import com.example.editor.StickerOverlayItem
import com.example.editor.StickerType
import com.example.editor.ToneCurveChannel
import com.example.editor.ToneCurvePoint
import com.example.editor.ToneCurveState
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.PostCaptureWatermarkTarget
import com.example.model.VolumeKeyAction
import com.example.model.WatermarkConfig
import com.example.model.WatermarkStyle
import com.example.ui.ResumeEditFloatingPill
import com.example.ui.components.CameraSettingsDialog
import com.example.ui.components.RecycleBinDialog
import com.example.ui.components.SettingsInfoTopic
import com.example.ui.components.StuDOLogo
import com.example.ui.components.WatermarkStudioScreen
import com.example.ui.theme.StuDOTheme
import com.example.util.RealCameraMetadata
import com.example.util.WatermarkPainter
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioSixUpgradesVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createTestBitmap(w: Int = 80, h: Int = 80, r: Int = 110, g: Int = 120, b: Int = 135): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(AndroidColor.rgb(r, g, b))
        return bmp
    }

    private fun avgLuminance(bmp: Bitmap): Double {
        var total = 0.0
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                val px = bmp.getPixel(x, y)
                total += 0.2126 * AndroidColor.red(px) + 0.7152 * AndroidColor.green(px) + 0.0722 * AndroidColor.blue(px)
            }
        }
        return total / (bmp.width * bmp.height)
    }

    @Test
    fun unified_monoline_s_dot_brand_drawables_mipmap_logos_and_watermarks_resolve_cleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // Adaptive icon layers + unified S+Dot vector drawable
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_studo_monoline_mark))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_foreground))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_background))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_monochrome))

        // Adaptive launcher icon resolves cleanly
        assertNotNull(ContextCompat.getDrawable(app, R.mipmap.ic_launcher))
        assertNotNull(ContextCompat.getDrawable(app, R.mipmap.ic_launcher_round))

        // Camera watermark stamps S+Dot emblem cleanly
        val photo = createTestBitmap(400, 300, 36, 40, 48)
        val stamped = WatermarkPainter.applyWatermark(
            source = photo,
            config = WatermarkConfig(isEnabled = true, style = WatermarkStyle.STUDIO_BRAND),
            metadata = RealCameraMetadata(
                deviceModel = "Pixel 9 Pro",
                focalLength = "24mm",
                aperture = "f/1.7",
                shutterSpeed = "1/250s",
                iso = "ISO 100"
            ),
            context = app
        )
        assertTrue(stamped.width == 400 && stamped.height == 300)

        // Photo Editor STUDIO_EMBLEM badge renders S+Dot emblem onto canvas
        val emblemCanvasBmp = createTestBitmap(240, 120, 20, 20, 24)
        val canvas = Canvas(emblemCanvasBmp)
        canvas.save()
        canvas.translate(120f, 60f)
        PhotoProcessingEngine.renderStickerBadge(
            canvas = canvas,
            sticker = StickerOverlayItem(type = StickerType.STUDIO_EMBLEM),
            density = 1.0f,
            metadata = null,
            context = app
        )
        canvas.restore()
        var goldPixelCount = 0
        for (y in 0 until emblemCanvasBmp.height) {
            for (x in 0 until emblemCanvasBmp.width) {
                val c = emblemCanvasBmp.getPixel(x, y)
                if (AndroidColor.red(c) > 190 && AndroidColor.green(c) > 140 && AndroidColor.blue(c) < 110) {
                    goldPixelCount++
                }
            }
        }
        assertTrue("Expected Champagne Gold pixels in rendered STUDIO_EMBLEM mark", goldPixelCount > 15)

        photo.recycle()
        stamped.recycle()
        emblemCanvasBmp.recycle()

        // StuDOLogo composes cleanly
        composeRule.setContent {
            StuDOTheme {
                StuDOLogo()
            }
        }
        composeRule.onNodeWithTag("studo_theme_logo").assertIsDisplayed()
    }

    @Test
    fun settings_long_press_title_shows_info_card_removes_info_icons_and_tap_dismisses() {
        composeRule.setContent {
            StuDOTheme {
                CameraSettingsDialog(
                    uiState = CameraUiState(isSettingsOpen = true, isRawSupportedOnCurrentLens = true),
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
        }

        // Verify no (i) info buttons exist anywhere
        composeRule.onNodeWithTag("settings_info_file_format").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_info_hdr").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_info_sheet").assertDoesNotExist()

        // Single tap on setting title does NOT open detail card
        composeRule.onNodeWithTag("settings_title_${SettingsInfoTopic.FILE_FORMAT.name.lowercase()}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_info_sheet").assertDoesNotExist()

        // Long-press on setting title opens floating frosted detail card
        composeTestRuleRetryLongPressAndDismiss()

        // Footer tip caption at bottom
        composeRule.onNodeWithTag("settings_lazy_column")
            .performScrollToNode(hasTestTag("settings_long_press_tip"))
        composeRule.onNodeWithTag("settings_long_press_tip").assertIsDisplayed()
        composeRule.onNodeWithText("Tip: Press & hold any setting title for details").assertIsDisplayed()
    }

    private fun composeTestRuleRetryLongPressAndDismiss() {
        composeRule.onNodeWithTag("settings_title_${SettingsInfoTopic.FILE_FORMAT.name.lowercase()}")
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_info_sheet").assertIsDisplayed()

        // Tapping outside (or anywhere on screen) dismisses immediately
        composeRule.onNodeWithTag("settings_dialog_surface").performTouchInput {
            click(Offset(width * 0.5f, height * 0.08f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_info_sheet").assertDoesNotExist()
    }

    @Test
    fun pro_exposure_range_filmic_rolloff_and_tone_curve_spline_math_work_accurately() {
        assertEquals(-4.0f, AdjustmentTool.EXPOSURE.minVal, 0.001f)
        assertEquals(4.0f, AdjustmentTool.EXPOSURE.maxVal, 0.001f)
        assertEquals("+4.00 EV", AdjustmentTool.EXPOSURE.formatValue(4.0f))
        assertEquals("-4.00 EV", AdjustmentTool.EXPOSURE.formatValue(-4.0f))

        val midGrey = createTestBitmap(40, 40, 128, 128, 128)
        val evPlus1 = PhotoProcessingEngine.processEditedBitmap(midGrey, PhotoAdjustmentState(exposure = 1.0f), PhotoFilterType.ORIGINAL)
        val evPlus4 = PhotoProcessingEngine.processEditedBitmap(midGrey, PhotoAdjustmentState(exposure = 4.0f), PhotoFilterType.ORIGINAL)
        val evMinus4 = PhotoProcessingEngine.processEditedBitmap(midGrey, PhotoAdjustmentState(exposure = -4.0f), PhotoFilterType.ORIGINAL)

        assertTrue(avgLuminance(evPlus1) > avgLuminance(midGrey))
        assertTrue(avgLuminance(evPlus4) >= avgLuminance(evPlus1))
        assertTrue("Filmic shoulder must keep highlights bounded <= 255", avgLuminance(evPlus4) <= 255.0)
        assertTrue("Deep negative EV must smoothly darken without underflow", avgLuminance(evMinus4) < 35.0)

        // Lifted RGB midtone curve lifts luminance cleanly
        val liftedCurve = ToneCurveState(
            rgbPoints = listOf(
                ToneCurvePoint(0f, 0f),
                ToneCurvePoint(0.5f, 0.78f),
                ToneCurvePoint(1f, 1f)
            )
        )
        val curvedOut = PhotoProcessingEngine.processEditedBitmap(
            midGrey,
            PhotoAdjustmentState(toneCurve = liftedCurve),
            PhotoFilterType.ORIGINAL
        )
        assertTrue(avgLuminance(curvedOut) > avgLuminance(midGrey) + 35.0)

        val hist = PhotoProcessingEngine.computeLuminanceHistogram(midGrey)
        assertEquals(64, hist.size)
        assertTrue(hist.all { it in 0f..1f })

        midGrey.recycle()
        evPlus1.recycle()
        evPlus4.recycle()
        evMinus4.recycle()
        curvedOut.recycle()
    }

    @Test
    fun photo_editor_streamlined_sliders_and_floating_curves_overlay_work_cleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File(app.cacheDir, "editor_curves_upgrade_test.jpg")
        val bmp = createTestBitmap(120, 90, 100, 130, 170)
        FileOutputStream(tempFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()

        composeRule.setContent {
            StuDOTheme {
                PhotoEditorScreen(
                    sourceUri = Uri.fromFile(tempFile),
                    onSaveSuccess = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("FINE-TUNE OVERVIEW (ALL)").fetchSemanticsNodes().isNotEmpty()
        }

        // Redundant big primary slider & icon carousel are removed
        composeRule.onNodeWithTag("tune_primary_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("tune_slider_exposure").assertIsDisplayed()
        composeRule.onNodeWithTag("tune_value_exposure").assertIsDisplayed()

        // Curves category chip opens Lightroom-style floating curve overlay
        composeRule.onNodeWithTag("tune_category_curves").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tone_curve_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("curve_channel_rgb").assertIsDisplayed()
        composeRule.onNodeWithTag("curve_channel_red").performClick()
        composeRule.onNodeWithTag("curve_channel_green").assertIsDisplayed()
        composeRule.onNodeWithTag("curve_channel_blue").assertIsDisplayed()
        composeRule.onNodeWithTag("curve_reset_button").assertIsDisplayed()
        composeRule.onNodeWithTag("tone_curve_canvas").assertIsDisplayed()

        // Double-tap value pill / slider reset + switching back to All hides floating overlay
        composeRule.onNodeWithTag("tune_category_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tone_curve_overlay").assertDoesNotExist()
        composeRule.onNodeWithTag("tune_slider_exposure").performTouchInput { doubleClick() }

        tempFile.delete()
    }

    @Test
    fun studo_bin_auto_purges_items_older_than_30_days_and_shows_subtitle() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val binRoot = File(app.filesDir, "studo_bin").apply { mkdirs() }
        val mediaDir = File(binRoot, "media").apply { mkdirs() }
        val manifestFile = File(binRoot, "manifest.json")

        val expiredFile = File(mediaDir, "expired_31d.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val recentFile = File(mediaDir, "recent_5d.jpg").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }

        val now = System.currentTimeMillis()
        val thirtyOneDaysMs = 31L * 24L * 60L * 60L * 1000L
        val fiveDaysMs = 5L * 24L * 60L * 60L * 1000L

        manifestFile.writeText(
            """
            [
              {
                "id": "expired-id",
                "originalUriString": "content://media/external/images/media/1",
                "binFilePath": "${expiredFile.canonicalPath}",
                "displayName": "StuDO_Old.jpg",
                "mimeType": "image/jpeg",
                "isVideo": false,
                "sizeBytes": 4,
                "width": 100,
                "height": 100,
                "durationMs": 0,
                "dateAddedSeconds": 1000,
                "deletedAtMillis": ${now - thirtyOneDaysMs},
                "relativePath": "Pictures/StuDO"
              },
              {
                "id": "recent-id",
                "originalUriString": "content://media/external/images/media/2",
                "binFilePath": "${recentFile.canonicalPath}",
                "displayName": "StuDO_Recent.jpg",
                "mimeType": "image/jpeg",
                "isVideo": false,
                "sizeBytes": 4,
                "width": 100,
                "height": 100,
                "durationMs": 0,
                "dateAddedSeconds": 1000,
                "deletedAtMillis": ${now - fiveDaysMs},
                "relativePath": "Pictures/StuDO"
              }
            ]
            """.trimIndent()
        )

        // Direct purge check + startup ViewModel auto-purge check
        val vm = CameraViewModel(app)
        delay(250)
        vm.refreshRecycleBinState()
        delay(250)

        assertFalse("31-day-old file must be purged on startup", expiredFile.exists())
        assertTrue("5-day-old file must remain in StuDO Bin", recentFile.exists())
        val remaining = RecycleBinManager(app).getBinItems()
        assertEquals(1, remaining.size)
        assertEquals("recent-id", remaining.first().id)

        // Header subtitle displayed in RecycleBinDialog
        composeRule.setContent {
            StuDOTheme {
                RecycleBinDialog(
                    binItems = remaining,
                    onRestore = {},
                    onPermanentDelete = {},
                    onClearBin = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("recycle_bin_auto_delete_subtitle").assertIsDisplayed()
        composeRule.onNodeWithText("Items auto-delete after 30 days").assertIsDisplayed()

        RecycleBinManager(app).clearBin()
        vm.onClearedForTestIfAny()
    }

    private fun CameraViewModel.onClearedForTestIfAny() = Unit

    @Test
    fun hardware_volume_keys_work_across_video_timelapse_slowmo_and_sports_burst() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = CameraViewModel(app)
        vm.setVolumeKeyAction(VolumeKeyAction.SHUTTER)

        // Video, Timelapse, Slow-Mo consume single press and ignore key repeats
        listOf(CameraMode.VIDEO, CameraMode.TIMELAPSE, CameraMode.SLOW_MOTION).forEach { mode ->
            vm.setCameraMode(mode)
            assertTrue(vm.handleVolumeKey(isVolumeUp = false, mediaCaptureManager = vm.mediaCaptureManager, isRepeat = false))
            assertTrue(vm.handleVolumeKey(isVolumeUp = false, mediaCaptureManager = vm.mediaCaptureManager, isRepeat = true))
            assertTrue(vm.handleVolumeKeyUp(isVolumeUp = false))
        }

        // Sports mode: pressing & releasing Volume Down triggers high-speed burst hold/release cleanly
        vm.setCameraMode(CameraMode.SPORTS)
        assertTrue(vm.handleVolumeKey(isVolumeUp = false, mediaCaptureManager = vm.mediaCaptureManager, isRepeat = false))
        assertTrue(vm.handleVolumeKey(isVolumeUp = false, mediaCaptureManager = vm.mediaCaptureManager, isRepeat = true))
        assertTrue(vm.handleVolumeKeyUp(isVolumeUp = false))

        // SYSTEM volume action leaves key handling to Android
        vm.setVolumeKeyAction(VolumeKeyAction.SYSTEM)
        assertFalse(vm.handleVolumeKey(isVolumeUp = false, mediaCaptureManager = vm.mediaCaptureManager, isRepeat = false))
        assertFalse(vm.handleVolumeKeyUp(isVolumeUp = false))
    }

    @Test
    fun proxy_preview_pipeline_scales_strictly_to_1080px_and_renders_synchronously(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val hiResFile = File(app.cacheDir, "proxy_hires_${System.nanoTime()}.jpg")
        val hiRes = createTestBitmap(2400, 3200, 110, 120, 130)
        FileOutputStream(hiResFile).use { hiRes.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        hiRes.recycle()

        val proxy = PhotoProcessingEngine.loadPreviewBitmap(app, Uri.fromFile(hiResFile), maxDimPx = 1080)
        assertNotNull(proxy)
        assertTrue(max(proxy!!.width, proxy.height) <= 1080)
        assertEquals(810, proxy.width)
        assertEquals(1080, proxy.height)

        val pipeline = PhotoEditorProxyPipeline()
        pipeline.bindSource(proxy)

        val frame1 = pipeline.renderSynchronous(
            source = proxy,
            adjustments = PhotoAdjustmentState(exposure = 1.25f),
            filter = PhotoFilterType.ORIGINAL,
            filterIntensity = 1.0f
        )
        assertNotNull(frame1)
        assertTrue(avgLuminance(frame1!!) > avgLuminance(proxy))

        val frame2 = pipeline.renderSynchronous(
            source = proxy,
            adjustments = PhotoAdjustmentState(
                exposure = 1.25f,
                toneCurve = ToneCurveState(
                    rgbPoints = listOf(ToneCurvePoint(0f, 0f), ToneCurvePoint(0.5f, 0.28f), ToneCurvePoint(1f, 1f))
                )
            ),
            filter = PhotoFilterType.ORIGINAL,
            filterIntensity = 1.0f
        )
        assertNotNull(frame2)
        assertNotSame("Ping-pong buffers must alternate synchronously", frame1, frame2)
        assertTrue(avgLuminance(frame2!!) < avgLuminance(frame1))

        pipeline.release()
        proxy.recycle()
        hiResFile.delete()
    }

    @Test
    fun tone_curve_overlay_uses_1_to_1_square_color_coded_channels_and_inner_labels() {
        assertEquals(0xFFE2B144.toInt(), ToneCurveChannel.RGB.accentColor.toArgb())
        assertEquals(0xFFFF4D4D.toInt(), ToneCurveChannel.RED.accentColor.toArgb())
        assertEquals(0xFF34C759.toInt(), ToneCurveChannel.GREEN.accentColor.toArgb())
        assertEquals(0xFF3B82F6.toInt(), ToneCurveChannel.BLUE.accentColor.toArgb())

        val app = ApplicationProvider.getApplicationContext<Application>()
        val tempFile = File(app.cacheDir, "editor_square_curve_${System.nanoTime()}.jpg")
        val bmp = createTestBitmap(160, 120, 95, 115, 145)
        FileOutputStream(tempFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()

        composeRule.setContent {
            StuDOTheme {
                PhotoEditorScreen(
                    sourceUri = Uri.fromFile(tempFile),
                    onSaveSuccess = {},
                    onDismiss = {},
                    onOpenCameraFromEditor = { _, _, _, _, _ -> }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("FINE-TUNE OVERVIEW (ALL)").fetchSemanticsNodes().isNotEmpty()
        }

        // Top-bar Camera button visible even for internal sessions, no floating pill
        composeRule.onNodeWithTag("editor_open_camera_button").assertIsDisplayed()
        composeRule.onNodeWithText("Open STU•D•O Camera").assertDoesNotExist()

        composeRule.onNodeWithTag("tune_category_curves").performClick()
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("tone_curve_overlay").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Tone Curve overlay must be 1:1 square, was ${bounds.width}x${bounds.height}",
            abs(bounds.width - bounds.height) < 3f
        )
        composeRule.onNodeWithTag("tone_curve_grid_labels").assertIsDisplayed()
        composeRule.onNodeWithText("Midtones").assertIsDisplayed()

        tempFile.delete()
    }

    @Test
    fun pause_and_resume_editor_draft_lifecycle_auto_deletes_on_discard_save_and_cold_launch() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        EditorDraftManager.clearDraftFilesOnExit(app)
        val photoFile = File(app.cacheDir, "draft_photo_${System.nanoTime()}.jpg")
        val bmp = createTestBitmap(120, 120, 100, 120, 140)
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        val photoUri = Uri.fromFile(photoFile)

        val savedState = androidx.lifecycle.SavedStateHandle()
        val vm = CameraViewModel(app, savedState)
        vm.openPhotoEditor(photoUri, isImported = false)

        val editedSnapshot = PhotoEditSnapshot(
            adjustments = PhotoAdjustmentState(
                exposure = 1.65f,
                highlights = -0.35f,
                toneCurve = ToneCurveState(
                    redPoints = listOf(ToneCurvePoint(0f, 0f), ToneCurvePoint(0.5f, 0.72f), ToneCurvePoint(1f, 1f))
                )
            ),
            filter = PhotoFilterType.PORTRA_400,
            filterIntensity = 0.8f
        )

        vm.pausePhotoEditorToCamera(
            snapshot = editedSnapshot,
            activeTab = EditorTab.ADJUST,
            selectedTuneCategory = AdjustmentCategory.CURVES,
            selectedCurveChannel = ToneCurveChannel.RED,
            previewBitmap = null
        )

        val draftFile = EditorDraftManager.draftFile(app)
        assertTrue("Paused edit must write editor_draft.json", draftFile.exists())
        assertTrue(savedState.contains(EditorDraftManager.SAVED_STATE_DRAFT_KEY))
        assertNotNull(vm.uiState.value.activeEditorDraft)
        assertFalse(vm.uiState.value.isPhotoEditorOpen)

        // Recreated ViewModel with same SavedStateHandle restores draft cleanly
        val recreatedVm = CameraViewModel(app, savedState)
        val restoredDraft = recreatedVm.uiState.value.activeEditorDraft
        assertNotNull(restoredDraft)
        assertEquals(1.65f, restoredDraft!!.snapshot.adjustments.exposure, 0.001f)
        assertEquals(ToneCurveChannel.RED, restoredDraft.selectedCurveChannel)
        assertEquals(AdjustmentCategory.CURVES, restoredDraft.selectedTuneCategory)

        // Resume Draft Pill composes in Camera viewfinder UI
        var resumedClicked = false
        composeRule.setContent {
            StuDOTheme {
                ResumeEditFloatingPill(draft = restoredDraft, onResume = { resumedClicked = true })
            }
        }
        composeRule.onNodeWithTag("camera_resume_edit_pill").assertIsDisplayed().performClick()
        assertTrue(resumedClicked)

        // Resuming opens Photo Editor with matching draft; discarding via closePhotoEditor() immediately wipes draft
        recreatedVm.resumeEditorDraft()
        assertTrue(recreatedVm.uiState.value.isPhotoEditorOpen)
        recreatedVm.closePhotoEditor()
        assertNull(recreatedVm.uiState.value.activeEditorDraft)
        assertFalse("Discard must immediately delete editor_draft.json", draftFile.exists())
        assertFalse(savedState.contains(EditorDraftManager.SAVED_STATE_DRAFT_KEY))

        // Pause again then verify exit/cold-launch wipe deletes file
        recreatedVm.openPhotoEditor(photoUri)
        recreatedVm.pausePhotoEditorToCamera(editedSnapshot, EditorTab.ADJUST, AdjustmentCategory.LIGHT, ToneCurveChannel.RGB)
        assertTrue(draftFile.exists())
        EditorDraftManager.clearDraftFilesOnExit(app)
        assertFalse("Cold-launch / exit cleanup must remove editor_draft.json", draftFile.exists())

        photoFile.delete()
    }

    @Test
    fun watermark_studio_post_capture_removes_clean_original_card_between_preview_and_sheet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cleanOrig = File(app.cacheDir, "wm_clean_layout_${System.nanoTime()}.jpg")
        val bmp = createTestBitmap(160, 120, 80, 90, 110)
        FileOutputStream(cleanOrig).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()

        val target = PostCaptureWatermarkTarget(
            galleryUri = Uri.fromFile(cleanOrig),
            originalId = "orig_layout_check",
            originalFilePath = cleanOrig.absolutePath,
            width = 4080,
            height = 3072,
            associatedConfig = WatermarkConfig(isEnabled = true, style = WatermarkStyle.LEICA_FRAME)
        )

        composeRule.setContent {
            StuDOTheme {
                WatermarkStudioScreen(
                    initialConfig = WatermarkConfig(isEnabled = true),
                    savedPresets = emptyList(),
                    onSaveConfig = {},
                    onSavePreset = { _, _ -> },
                    onDeletePreset = {},
                    onDismiss = {},
                    postCaptureTarget = target
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Clean Original Active (4080×3072)").assertDoesNotExist()
        composeRule.onNodeWithText("Clean Original Active").assertDoesNotExist()
        composeRule.onNodeWithTag("studio_post_capture_watermark_toggle").assertIsDisplayed()

        cleanOrig.delete()
    }
}
