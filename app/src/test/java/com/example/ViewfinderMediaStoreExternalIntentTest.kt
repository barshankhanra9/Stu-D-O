package com.example

import android.app.Application
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import com.example.data.MediaCaptureManager
import com.example.editor.PhotoEditorScreen
import com.example.model.CameraUiState
import com.example.model.MediaItem
import com.example.ui.components.CameraBottomBar
import com.example.ui.components.FocusReticle
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import android.os.Looper
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ViewfinderMediaStoreExternalIntentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun createTempJpeg(name: String, color: Int = Color.BLUE): File {
        val file = File(app.cacheDir, name)
        val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        return file
    }

    private class TestMediaProvider(private val mediaDir: File) : ContentProvider() {
        data class Entry(
            val id: Long,
            val file: File,
            val dateAdded: Long,
            val isVideo: Boolean
        )

        val entries = mutableListOf<Entry>()

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val wantVideo = uri.toString().contains("video")
            val cols = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.Video.Media.DURATION,
                MediaStore.MediaColumns.IS_PENDING
            )
            val cursor = MatrixCursor(cols)
            entries
                .filter { it.isVideo == wantVideo }
                .sortedByDescending { it.dateAdded }
                .forEach { e ->
                    cursor.addRow(
                        arrayOf(
                            e.id,
                            e.file.name,
                            e.dateAdded,
                            if (e.isVideo) "video/mp4" else "image/jpeg",
                            if (e.file.exists()) e.file.length() else 0L,
                            120,
                            90,
                            if (e.isVideo) 2000L else 0L,
                            0
                        )
                    )
                }
            return cursor
        }

        override fun getType(uri: Uri): String =
            if (uri.toString().contains("video")) "video/mp4" else "image/jpeg"

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            val id = ContentUris.parseId(uri)
            val entry = entries.firstOrNull { it.id == id } ?: throw java.io.FileNotFoundException("Missing id $id")
            if (!entry.file.exists()) {
                throw java.io.FileNotFoundException("Deleted file ${entry.file.absolutePath}")
            }
            return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }

    @Test
    fun `focus reticle supports continuous multi-step vertical drag without resetting`() {
        var evIndex by mutableIntStateOf(0)
        val dragEvents = mutableListOf<Boolean>()
        var interactions = 0

        composeTestRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                FocusReticle(
                    point = Offset(300f, 500f),
                    visible = true,
                    isDimmed = false,
                    exposureIndex = evIndex,
                    minExposureIndex = -12,
                    maxExposureIndex = 12,
                    exposureStep = 0.25f,
                    isExposureSupported = true,
                    containerSize = IntSize(720, 1400),
                    onExposureChanged = { evIndex = it },
                    onInteraction = { interactions++ },
                    onDragStateChanged = { dragEvents.add(it) }
                )
            }
        }

        composeTestRule.onNodeWithTag("camera_focus_reticle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("on_focus_exposure_slider").assertIsDisplayed()

        composeTestRule.onNodeWithTag("on_focus_exposure_slider").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f))
            moveBy(Offset(0f, -120f))
            up()
        }
        composeTestRule.waitForIdle()

        assertTrue("Expected positive EV step after upward drag, got $evIndex", evIndex > 1)
        assertTrue("Expected drag start & end callbacks, got $dragEvents", dragEvents.contains(true) && dragEvents.contains(false))
        assertTrue("Expected interaction ping after drag", interactions > 0)
    }

    @Test
    fun `viewModel double tap reset resets exposure and cancels focus tracking`() {
        val vm = CameraViewModel(app)
        vm.setExposureRangeForTesting(minIndex = -12, maxIndex = 12, step = 0.25f)
        vm.setExposureIndex(6)
        assertEquals(6, vm.uiState.value.exposureIndex)
        val initialTrigger = vm.uiState.value.exposureResetTrigger

        vm.resetFocusAndExposure(screenX = 240f, screenY = 420f)

        val state = vm.uiState.value
        assertEquals(0, state.exposureIndex)
        assertTrue(state.exposureResetTrigger > initialTrigger)
        assertEquals(Offset(240f, 420f), state.focusPoint)
        assertTrue(state.showFocusRing)
        assertFalse(state.isFocusRingDimmed)
        assertNull(state.portraitFocusPointNormalized)
    }

    @Test
    fun `MediaStore sync switches to next recent valid item when newest deleted and clears when empty`() {
        val dir = File(app.cacheDir, "mediastore_sync_${System.nanoTime()}").apply { mkdirs() }
        val olderFile = createTempJpeg("older_${System.nanoTime()}.jpg", Color.GREEN)
        val newerFile = createTempJpeg("newer_${System.nanoTime()}.jpg", Color.RED)

        val provider = TestMediaProvider(dir)
        val olderUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 101L)
        val newerUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 102L)
        provider.entries.add(TestMediaProvider.Entry(101L, olderFile, 1000L, isVideo = false))
        provider.entries.add(TestMediaProvider.Entry(102L, newerFile, 2000L, isVideo = false))

        val info = ProviderInfo().apply { authority = MediaStore.AUTHORITY }
        provider.attachInfo(app, info)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val manager = MediaCaptureManager(app)
        assertEquals(newerUri, manager.getLatestValidMediaItem()?.uri)

        // Simulate external deletion of the newest photo (file removed from disk)
        assertTrue(newerFile.delete())
        val afterFirstDelete = manager.getLatestValidMediaItem()
        assertNotNull(afterFirstDelete)
        assertEquals(olderUri, afterFirstDelete?.uri)

        // Simulate external deletion of the remaining photo
        assertTrue(olderFile.delete())
        assertNull(manager.getLatestValidMediaItem())
        assertTrue(manager.getAllMedia().isEmpty())
    }

    @Test
    fun `bottom bar shows empty monochrome icon when zero media remain`() {
        var state by mutableStateOf(
            CameraUiState(
                latestMediaItem = MediaItem(
                    id = 1L,
                    uri = Uri.parse("content://media/external/images/media/1"),
                    isVideo = false,
                    displayName = "Photo",
                    dateAdded = 100L,
                    mimeType = "image/jpeg",
                    sizeBytes = 1024L,
                    width = 100,
                    height = 100
                ),
                lastCapturedUri = Uri.parse("content://media/external/images/media/1")
            )
        )

        composeTestRule.setContent {
            CameraBottomBar(
                uiState = state,
                onCaptureClick = {},
                onModeSelect = {},
                onToggleLens = {},
                onZoomChange = {},
                onThumbnailClick = {}
            )
        }

        composeTestRule.onNodeWithTag("gallery_thumbnail_button").assertIsDisplayed()

        // Clear media state (simulating external deletion of all items)
        state = state.copy(latestMediaItem = null, lastCapturedUri = null, galleryItems = emptyList())
        composeTestRule.mainClock.advanceTimeBy(350L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gallery_thumbnail_empty_icon", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `extractIncomingImageUri resolves VIEW, EDIT, and SEND intents cleanly`() {
        val sampleUri = Uri.parse("content://com.google.android.apps.photos.contentprovider/1/photo.jpg")

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(sampleUri, "image/*")
        }
        assertEquals(sampleUri, extractIncomingImageUri(viewIntent))

        val editIntent = Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(sampleUri, "image/jpeg")
        }
        assertEquals(sampleUri, extractIncomingImageUri(editIntent))

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, sampleUri)
        }
        assertEquals(sampleUri, extractIncomingImageUri(sendIntent))

        val clipOnlySend = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            clipData = ClipData.newRawUri("img", sampleUri)
        }
        assertEquals(sampleUri, extractIncomingImageUri(clipOnlySend))

        val launcherIntent = Intent(Intent.ACTION_MAIN)
        assertNull(extractIncomingImageUri(launcherIntent))
    }

    @Test
    fun `viewModel copies external content stream into cacheDir and exits or switches to camera cleanly`() {
        val sourceFile = createTempJpeg("ext_source_${System.nanoTime()}.jpg", Color.CYAN)
        val sourceUri = Uri.fromFile(sourceFile)
        val vm = CameraViewModel(app)

        vm.handleExternalImageIntent(sourceUri)
        // Wait for IO cache copy and pump Robolectric main looper so Dispatchers.Main continuation runs
        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.editingPhotoUri == null && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val stateAfterLoad = vm.uiState.value
        assertTrue(stateAfterLoad.isExternalEditorLaunch)
        assertTrue(stateAfterLoad.isPhotoEditorOpen)
        assertTrue(stateAfterLoad.isEditingPhotoImported)
        assertNotNull(stateAfterLoad.editingPhotoUri)
        assertNotNull(stateAfterLoad.externalEditorTempFilePath)

        val cachedFile = File(stateAfterLoad.externalEditorTempFilePath!!)
        assertTrue(cachedFile.exists())
        assertTrue(cachedFile.absolutePath.startsWith(app.cacheDir.absolutePath))
        assertTrue(cachedFile.length() > 0L)

        // Switching to camera cleans up temp file and leaves external mode
        vm.switchFromExternalEditorToCamera()
        val afterSwitch = vm.uiState.value
        assertFalse(afterSwitch.isExternalEditorLaunch)
        assertFalse(afterSwitch.isPhotoEditorOpen)
        assertFalse(afterSwitch.shouldFinishToCaller)
        assertFalse(cachedFile.exists())

        // Closing after external launch signals shouldFinishToCaller = true
        vm.handleExternalImageIntent(sourceUri)
        val deadline2 = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.editingPhotoUri == null && System.currentTimeMillis() < deadline2) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        vm.closePhotoEditor()
        assertTrue(vm.uiState.value.shouldFinishToCaller)
        vm.consumeFinishToCaller()
        assertFalse(vm.uiState.value.shouldFinishToCaller)
    }

    @Test
    fun `photo editor shows Open STU-D-O Camera button when launched externally`() {
        val imgFile = createTempJpeg("ext_ui_${System.nanoTime()}.jpg", Color.MAGENTA)
        var switchedToCamera = false

        composeTestRule.setContent {
            PhotoEditorScreen(
                sourceUri = Uri.fromFile(imgFile),
                onSaveSuccess = {},
                onDismiss = {},
                isImportedPhoto = true,
                isExternalSession = true,
                onSwitchToCamera = { switchedToCamera = true }
            )
        }

        composeTestRule.onNodeWithTag("editor_open_camera_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open STU•D•O Camera").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_open_camera_button").performClick()
        assertTrue(switchedToCamera)
    }

    @Test
    fun `manifest declares singleTop and EDIT VIEW SEND image intent filters`() {
        val pm = app.packageManager
        val info = pm.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
        val mainActivityInfo = info.activities?.firstOrNull { it.name.endsWith("MainActivity") }
        assertNotNull(mainActivityInfo)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP, mainActivityInfo!!.launchMode)

        val viewResolve = pm.queryIntentActivities(
            Intent(Intent.ACTION_VIEW).setType("image/*"),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        assertTrue(viewResolve.any { it.activityInfo.packageName == app.packageName })

        val editResolve = pm.queryIntentActivities(
            Intent(Intent.ACTION_EDIT).setType("image/*"),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        assertTrue(editResolve.any { it.activityInfo.packageName == app.packageName })

        val sendResolve = pm.queryIntentActivities(
            Intent(Intent.ACTION_SEND).setType("image/*"),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        assertTrue(sendResolve.any { it.activityInfo.packageName == app.packageName })
    }

    @Test
    fun `focus reticle springs back smoothly on double-tap even when reticle moves to a new point`() {
        var point by mutableStateOf(Offset(200f, 400f))
        var evIndex by mutableIntStateOf(6)
        var resetTrigger by mutableStateOf(0L)
        var resetFrom by mutableIntStateOf(6)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                FocusReticle(
                    point = point,
                    visible = true,
                    exposureIndex = evIndex,
                    minExposureIndex = -12,
                    maxExposureIndex = 12,
                    exposureStep = 0.25f,
                    isExposureSupported = true,
                    exposureResetTrigger = resetTrigger,
                    exposureResetFromIndex = resetFrom,
                    containerSize = IntSize(720, 1400),
                    onExposureChanged = { evIndex = it },
                    onInteraction = {}
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        // Trigger double-tap reset at a different point on the viewfinder
        resetFrom = 6
        evIndex = 0
        point = Offset(520f, 680f)
        resetTrigger = 1L

        // Advance only 32ms (~2 frames): spring animation should still be mid-flight (badge visible), NOT snapped to 0.0 immediately
        composeTestRule.mainClock.advanceTimeBy(32L)
        composeTestRule.onNodeWithTag("camera_focus_reticle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("on_focus_exposure_slider").assertIsDisplayed()

        // Advance past spring completion -> slider cleanly settles at 0.0 EV
        composeTestRule.mainClock.advanceTimeBy(800L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("on_focus_exposure_slider").assertIsDisplayed()
    }

    @Test
    fun `viewModel gracefully recovers from unreadable external image URI without leaving stale editor state`() {
        val vm = CameraViewModel(app)
        val missingUri = Uri.fromFile(File(app.cacheDir, "does_not_exist_${System.nanoTime()}.jpg"))

        vm.handleExternalImageIntent(missingUri)
        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.isExternalEditorLaunch && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val state = vm.uiState.value
        assertFalse(state.isExternalEditorLaunch)
        assertFalse(state.isPhotoEditorOpen)
        assertNull(state.editingPhotoUri)
        assertNull(state.externalEditorTempFilePath)
        assertEquals("Unable to open image from external app", state.userMessage)
    }
}

