package com.example

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Size
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppCaptureSaveCoordinator
import com.example.data.CaptureSaveForegroundService
import com.example.model.CameraFilter
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CaptureAspectRatio
import com.example.model.PortraitPreviewStrategy
import com.example.ui.components.CameraBottomBar
import com.example.ui.components.CameraViewfinder
import com.example.ui.components.buildHighResPreviewResolutionSelector
import com.example.ui.components.resolvePreviewImplementationMode
import com.example.ui.components.targetPreviewResolutionForAspect
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CameraReliabilityAndViewfinderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppCaptureSaveCoordinator.init(app)
        AppCaptureSaveCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        AppCaptureSaveCoordinator.resetForTesting()
    }

    @Test
    fun `thumbnail save confirmation remains untriggered while save is in flight and fires only after MediaStore commit`() = runBlocking {
        val vmStore = androidx.lifecycle.ViewModelStore()
        val viewModel = androidx.lifecycle.ViewModelProvider(
            vmStore,
            androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        )[CameraViewModel::class.java]
        try {
            assertEquals(0L, viewModel.uiState.value.shutterFlashTrigger)
            assertEquals(0L, viewModel.uiState.value.thumbnailSaveConfirmTrigger)
            assertNull(viewModel.instantThumbnailBitmap.value)

            // Simulate shutter start / background save in-flight: thumbnail must NOT confirm yet
            val token = AppCaptureSaveCoordinator.beginExternalSave()
            var waitElapsed = 0L
            while (viewModel.uiState.value.inFlightCapturesCount != 1 && waitElapsed < 2_000L) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                delay(20L)
                waitElapsed += 20L
            }
            assertEquals(1, viewModel.uiState.value.inFlightCapturesCount)
            assertTrue(viewModel.uiState.value.isSavingMedia)
            assertEquals(0L, viewModel.uiState.value.thumbnailSaveConfirmTrigger)
            assertNull(viewModel.instantThumbnailBitmap.value)

            // Commit photo via coordinator -> updates lastCapturedUri and triggers thumbnailSaveConfirmTrigger
            val committedUri = Uri.parse("content://media/external/images/media/90421")
            AppCaptureSaveCoordinator.notifyMediaCommitted(
                uri = committedUri,
                isVideo = false,
                displayName = "STUDO_IMG_90421.jpg",
                width = 4032,
                height = 3024,
                sizeBytes = 2_450_000L
            )
            AppCaptureSaveCoordinator.completeExternalSave(token)

            // Drain main-thread flow collection
            var elapsed = 0L
            while (viewModel.uiState.value.lastCapturedUri != committedUri && elapsed < 2_000L) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                delay(20L)
                elapsed += 20L
            }

            assertEquals(committedUri, viewModel.uiState.value.lastCapturedUri)
            assertTrue(viewModel.uiState.value.thumbnailSaveConfirmTrigger > 0L)
            assertFalse(viewModel.uiState.value.isSavingMedia)
            assertNull(viewModel.instantThumbnailBitmap.value)
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun `bottom bar renders separate shutter flash and save-confirmed thumbnail without crash`() {
        val savedUri = Uri.parse("content://media/external/images/media/7788")
        var uiState by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PHOTO,
                isCameraReady = true,
                shutterFlashTrigger = 0L,
                thumbnailSaveConfirmTrigger = 0L,
                lastCapturedUri = null
            )
        )

        composeTestRule.setContent {
            CameraBottomBar(
                uiState = uiState,
                onCaptureClick = {},
                onModeSelect = {},
                onToggleLens = {},
                onZoomChange = {},
                onThumbnailClick = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gallery_thumbnail_button").assertIsDisplayed()

        // Step 1: Shutter fires only (shutterFlashTrigger updated, no commit trigger yet)
        uiState = uiState.copy(shutterFlashTrigger = 1001L)
        composeTestRule.waitForIdle()
        assertEquals(0L, uiState.thumbnailSaveConfirmTrigger)
        composeTestRule.onNodeWithTag("camera_shutter_button").assertIsDisplayed()

        // Step 2: Background save commits to MediaStore -> updates URI + thumbnailSaveConfirmTrigger
        uiState = uiState.copy(
            lastCapturedUri = savedUri,
            thumbnailSaveConfirmTrigger = 2002L
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gallery_thumbnail_button").assertIsDisplayed()
    }

    @Test
    fun `application save coordinator completes non-cancellable save even if UI scope cancels`() = runBlocking {
        val callerUiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val allowWriteFinish = CompletableDeferred<Unit>()
        val writeCompleted = CompletableDeferred<Boolean>()

        val saveJob = AppCaptureSaveCoordinator.launchNonCancellableSave(label = "test_photo_write") {
            allowWriteFinish.await()
            writeCompleted.complete(true)
        }

        // Simulate immediate navigation / Activity minimize cancelling caller's UI scope
        callerUiScope.cancel()
        assertTrue(AppCaptureSaveCoordinator.hasPendingSaves())
        assertEquals(1, AppCaptureSaveCoordinator.currentPendingSaveCount())

        // Allow IO write to finish after caller scope is dead
        allowWriteFinish.complete(Unit)
        saveJob.join()

        assertTrue(writeCompleted.await())
        assertFalse(AppCaptureSaveCoordinator.hasPendingSaves())
        assertEquals(0, AppCaptureSaveCoordinator.currentPendingSaveCount())
    }

    @Test
    fun `external save token release is idempotent`() {
        val token = AppCaptureSaveCoordinator.beginExternalSave()
        assertEquals(1, AppCaptureSaveCoordinator.currentPendingSaveCount())

        AppCaptureSaveCoordinator.completeExternalSave(token)
        assertEquals(0, AppCaptureSaveCoordinator.currentPendingSaveCount())

        // Duplicate completion call must not underflow
        AppCaptureSaveCoordinator.completeExternalSave(token)
        assertEquals(0, AppCaptureSaveCoordinator.currentPendingSaveCount())
        assertFalse(AppCaptureSaveCoordinator.hasPendingSaves())
    }

    @Test
    fun `MainActivity starts short foreground service onStop when saves are in-flight and drains cleanly`() {
        val token = AppCaptureSaveCoordinator.beginExternalSave()
        assertTrue(AppCaptureSaveCoordinator.hasPendingSaves())

        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()

        var serviceController: org.robolectric.android.controller.ServiceController<CaptureSaveForegroundService>? = null
        try {
            // Clear any prior started services before simulating Home / minimize -> onStop
            val shadowApp = Shadows.shadowOf(app)
            shadowApp.clearStartedServices()

            controller.pause().stop()

            val startedServiceIntent: Intent? = shadowApp.nextStartedService
            assertNotNull("Expected CaptureSaveForegroundService to start when minimizing with pending save", startedServiceIntent)
            assertEquals(
                CaptureSaveForegroundService::class.java.name,
                startedServiceIntent?.component?.className
            )

            // Verify service drains and completes when queue finishes
            serviceController = Robolectric.buildService(CaptureSaveForegroundService::class.java, startedServiceIntent)
                .create()
                .startCommand(0, 1)
            AppCaptureSaveCoordinator.completeExternalSave(token)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(AppCaptureSaveCoordinator.hasPendingSaves())
        } finally {
            serviceController?.destroy()
            AppCaptureSaveCoordinator.completeExternalSave(token)
            (controller.get().window?.decorView as? android.view.ViewGroup)?.removeAllViews()
            controller.destroy()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `preview resolution targets 1440x1080 for 4-3 and 1920x1080 for 16-9 with framerate priority`() {
        assertEquals(Size(1440, 1080), targetPreviewResolutionForAspect(is16by9 = false))
        assertEquals(Size(1920, 1080), targetPreviewResolutionForAspect(is16by9 = true))

        val selector43 = buildHighResPreviewResolutionSelector(
            is16by9 = false,
            sharedAspectStrategy = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        )
        assertEquals(
            ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION,
            selector43.allowedResolutionMode
        )
        assertEquals(Size(1440, 1080), selector43.resolutionStrategy?.boundSize)

        val selector169 = buildHighResPreviewResolutionSelector(
            is16by9 = true,
            sharedAspectStrategy = AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
        )
        assertEquals(
            ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION,
            selector169.allowedResolutionMode
        )
        assertEquals(Size(1920, 1080), selector169.resolutionStrategy?.boundSize)
    }

    @Test
    fun `preview implementation mode uses PERFORMANCE by default and switches to COMPATIBLE for filters or spot color`() {
        // Default crisp SurfaceView mode
        assertEquals(
            PreviewView.ImplementationMode.PERFORMANCE,
            resolvePreviewImplementationMode(
                selectedFilter = CameraFilter.NATURAL,
                isGlPortraitBlurVisible = false,
                isSpotColorMode = false
            )
        )

        // Standard viewfinder with live Compose filter -> TextureView (COMPATIBLE)
        assertEquals(
            PreviewView.ImplementationMode.COMPATIBLE,
            resolvePreviewImplementationMode(
                selectedFilter = CameraFilter.LEICA_VIVID,
                isGlPortraitBlurVisible = false,
                isSpotColorMode = false
            )
        )

        // Portrait AI + GL Bokeh handles filters directly on OpenGL ES 2.0 -> keep PERFORMANCE
        assertEquals(
            PreviewView.ImplementationMode.PERFORMANCE,
            resolvePreviewImplementationMode(
                selectedFilter = CameraFilter.LEICA_VIVID,
                isGlPortraitBlurVisible = true,
                isSpotColorMode = false
            )
        )

        // Spot Color preview -> COMPATIBLE
        assertEquals(
            PreviewView.ImplementationMode.COMPATIBLE,
            resolvePreviewImplementationMode(
                selectedFilter = CameraFilter.NATURAL,
                isGlPortraitBlurVisible = false,
                isSpotColorMode = true
            )
        )
    }

    @Test
    fun `viewfinder renders edge-to-edge sharp rectangular frame and preserves Portrait GL Bokeh surface`() {
        var state by mutableStateOf(
            CameraUiState(
                cameraMode = CameraMode.PHOTO,
                aspectRatio = CaptureAspectRatio.RATIO_4_3,
                selectedFilter = CameraFilter.NATURAL,
                isStreaming = true,
                isSettingsOpen = false
            )
        )

        composeTestRule.setContent {
            CameraViewfinder(
                uiState = state,
                onCameraBound = { _, _, _, _ -> },
                onStreamStateChanged = {},
                onPinchZoom = {},
                onTapToFocus = { _, _, _ -> }
            )
        }
        composeTestRule.waitForIdle()

        val frameNode = composeTestRule.onNodeWithTag("camera_viewfinder_frame")
        frameNode.assertIsDisplayed()
        // Edge-to-edge 4:3 on 412dp wide root (no 10.dp horizontal frame inset)
        val bounds = frameNode.getUnclippedBoundsInRoot()
        val widthDp = bounds.right.value - bounds.left.value
        assertTrue("Expected edge-to-edge width >= 410dp, was $widthDp", widthDp >= 410f)

        // Switch to live Color Filter -> swaps cleanly to COMPATIBLE TextureView without crash
        state = state.copy(selectedFilter = CameraFilter.LEICA_VIVID)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_viewfinder_frame").assertIsDisplayed()

        // Switch to Portrait AI + GL Bokeh -> GL surface remains intact inside the rectangular frame
        state = state.copy(
            cameraMode = CameraMode.PORTRAIT,
            portraitPreviewStrategy = PortraitPreviewStrategy.UNIVERSAL_GL_SHADER,
            isPortraitLiveBlurPausedByWatchdog = false,
            aspectRatio = CaptureAspectRatio.RATIO_16_9
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_viewfinder_frame").assertIsDisplayed()
        composeTestRule.onNodeWithTag("portrait_gl_live_blur_surface").assertIsDisplayed()
    }
}
