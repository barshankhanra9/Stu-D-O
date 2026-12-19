package com.example

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import android.location.Location
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.utils.ExifData
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.data.AppCaptureSaveCoordinator
import com.example.data.CaptureSaveForegroundService
import com.example.data.MediaCaptureManager
import com.example.data.PendingPhotoMetadata
import com.example.data.PendingSaveCallbackRegistry
import com.example.data.SaveMediaWorker
import com.example.mode.OpenCvPanoramaStitcher
import com.example.mode.PanoramaModeController
import com.example.mode.YuvFrameSnapshot
import com.example.model.CameraFilter
import com.example.model.CameraUiState
import com.example.model.CaptureAspectRatio
import com.example.model.WatermarkConfig
import com.example.model.WatermarkFont
import com.example.model.WatermarkLogoAlignment
import com.example.model.WatermarkLogoType
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import com.example.model.WatermarkTextAlignment
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CameraReliabilityUpgradesTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        AppCaptureSaveCoordinator.init(app)
        AppCaptureSaveCoordinator.resetForTesting()
        PendingSaveCallbackRegistry.clearForTesting()
        SaveMediaWorker.getPendingSavesDir(app).listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        PendingSaveCallbackRegistry.clearForTesting()
        AppCaptureSaveCoordinator.resetForTesting()
        SaveMediaWorker.getPendingSavesDir(app).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun `panorama resolution selector targets 2560x1920 with closest higher then lower and high res mode`() {
        val selector = PanoramaModeController.buildPanoramaResolutionSelector()
        assertEquals(
            ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE,
            selector.allowedResolutionMode
        )
        val strategy = selector.resolutionStrategy
        assertNotNull(strategy)
        assertEquals(Size(2560, 1920), strategy!!.boundSize)
        assertEquals(
            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            strategy.fallbackRule
        )
        assertEquals(95, PanoramaModeController.OUTPUT_JPEG_QUALITY)
        val builder = PanoramaModeController.buildPanoramaImageAnalysisBuilder(Surface.ROTATION_90)
        assertNotNull(builder.build())
    }

    @Test
    fun `panorama capture request options always set continuous picture autofocus`() {
        val locked = PanoramaModeController.buildPanoramaCaptureRequestOptions(lockAeAwb = true)
        assertEquals(
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            locked.getCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE)
        )
        assertEquals(true, locked.getCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK))
        assertEquals(true, locked.getCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK))

        val unlocked = PanoramaModeController.buildPanoramaCaptureRequestOptions(lockAeAwb = false)
        assertEquals(
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            unlocked.getCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE)
        )
        assertEquals(false, unlocked.getCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK))
        assertEquals(false, unlocked.getCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK))
    }

    @Test
    fun `panorama stitcher preserves full keyframe resolution and rotates portrait snapshots upright`() {
        val config = OpenCvPanoramaStitcher.StitcherConfig()
        assertEquals(0.6, config.registrationResol, 1e-6)
        assertEquals(-1.0, config.composeResol, 1e-6)

        val large = Bitmap.createBitmap(3400, 1800, Bitmap.Config.ARGB_8888)
        val keptFull = OpenCvPanoramaStitcher.normalizeKeyframeBitmap(large, maxDimensionPx = Int.MAX_VALUE)
        assertEquals(3400, keptFull.width)
        assertEquals(1800, keptFull.height)

        val rawW = 64
        val rawH = 36
        val ySize = rawW * rawH
        val uvW = rawW / 2
        val uvH = rawH / 2
        val uvSize = uvW * uvH
        val snapshot = YuvFrameSnapshot(
            width = rawW,
            height = rawH,
            rotationDegrees = 90,
            isFrontCamera = false,
            yCapacity = ySize,
            uvCapacity = uvSize
        ).apply {
            this.ySize = ySize
            this.uvWidth = uvW
            this.uvHeight = uvH
            this.uvSize = uvSize
            yPlane.fill(128.toByte())
            uPlane.fill(128.toByte())
            vPlane.fill(128.toByte())
        }
        val upright = OpenCvPanoramaStitcher.decodeSnapshotToUprightKeyframe(
            snapshot = snapshot,
            maxDimensionPx = Int.MAX_VALUE
        )
        assertNotNull(upright)
        // Sensor 64x36 rotated 90 degrees upright must become 36x64 before stitching
        assertEquals(rawH, upright!!.width)
        assertEquals(rawW, upright.height)
    }

    @Test
    fun `pending photo metadata round-trips full capture and watermark state through JSON`() {
        val watermark = WatermarkConfig(
            isEnabled = true,
            style = WatermarkStyle.LEICA_FRAME,
            customText = "STU•D•O Capture",
            secondaryText = "24mm f/1.8",
            position = WatermarkPosition.BOTTOM_CENTER,
            customOffsetX = 0.42f,
            customOffsetY = 0.88f,
            font = WatermarkFont.SERIF,
            isBold = false,
            fontSizeScale = 1.25f,
            textColorHex = "#F5F5F5",
            letterSpacing = 0.08f,
            hasShadow = false,
            textOpacity = 0.9f,
            lineSpacing = 1.3f,
            textAlignment = WatermarkTextAlignment.CENTER,
            logoType = WatermarkLogoType.CUSTOM,
            customLogoUri = "content://media/external/images/media/77",
            logoScale = 1.15f,
            logoOpacity = 0.85f,
            logoSpacingDp = 16,
            logoAlignment = WatermarkLogoAlignment.END,
            backgroundOpacity = 0.7f,
            backgroundColorHex = "#101010",
            borderThicknessDp = 2,
            cornerRadiusDp = 8,
            paddingDp = 20,
            rotationDegrees = 1.5f,
            marginScale = 1.1f,
            showManufacturer = false,
            showDateTime = true,
            showDeviceModel = true,
            showLensInfo = false,
            showExifSpecs = true,
            showResolution = true
        )
        val original = PendingPhotoMetadata(
            captureId = "cap_123",
            fileName = "StuDO_123.jpg",
            rotationDegrees = 90,
            aspectRatioName = CaptureAspectRatio.RATIO_16_9.name,
            fullScreenAspectRatio = 0.46f,
            filterName = CameraFilter.LEICA_VIVID.name,
            isFrontCamera = true,
            mirrorSelfie = false,
            isSaveLocation = true,
            latitude = 37.4220,
            longitude = -122.0841,
            altitude = 15.5,
            hasAltitude = true,
            locationTime = 1700000000000L,
            locationProvider = "fused",
            activeFocalLengthMm = 26f,
            retainCleanOriginal = true,
            watermarkCacheLimitBytes = 64_000_000L,
            isPortraitMode = true,
            portraitBlurIntensity = 0.78f,
            portraitFocusX = 0.35f,
            portraitFocusY = 0.65f,
            isPortraitOemBokehCapture = true,
            applySoftwareHdrToneMapping = true,
            watermarkConfig = watermark
        )

        val restored = PendingPhotoMetadata.fromJsonString(original.toJsonString())
        assertEquals(original, restored)
        val loc = restored.toLocationOrNull()
        assertNotNull(loc)
        assertEquals(37.4220, loc!!.latitude, 1e-6)
        assertEquals(-122.0841, loc.longitude, 1e-6)
        assertEquals(15.5, loc.altitude, 1e-6)
        assertEquals(CaptureAspectRatio.RATIO_16_9, restored.toAspectRatio())
        assertEquals(CameraFilter.LEICA_VIVID, restored.toFilter())
    }

    @Test
    fun `persistImageProxyAndEnqueueSave copies bytes closes proxy and enqueues expedited SaveMediaWorker`() {
        val jpegOut = java.io.ByteArrayOutputStream()
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, jpegOut)
        val sampleBytes = jpegOut.toByteArray()
        val fakeProxy = FakeJpegImageProxy(bytes = sampleBytes, rotation = 90)
        val saveToken = AppCaptureSaveCoordinator.beginExternalSave()
        val manager = MediaCaptureManager(app)
        val captureId = "test_cap_001"

        var saveError: Throwable? = null
        val savedFile = manager.persistImageProxyAndEnqueueSave(
            image = fakeProxy,
            captureId = captureId,
            fileName = "StuDO_test_001.jpg",
            captureLocation = Location("gps").apply {
                latitude = 37.0
                longitude = -122.0
            },
            aspectRatio = CaptureAspectRatio.RATIO_4_3,
            fullScreenAspectRatio = 0.45f,
            filter = CameraFilter.NATURAL,
            isFrontCamera = false,
            mirrorSelfie = true,
            watermarkConfig = null,
            isSaveLocation = true,
            activeFocalLengthMm = 24f,
            retainCleanOriginal = false,
            watermarkCacheLimitBytes = 0L,
            isPortraitMode = false,
            portraitBlurIntensity = 0.62f,
            portraitFocusX = null,
            portraitFocusY = null,
            isPortraitOemBokehCapture = false,
            applySoftwareHdrToneMapping = false,
            liveContext = PendingSaveCallbackRegistry.LiveCaptureContext(
                saveToken = saveToken,
                onError = { saveError = it }
            )
        )

        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("ImageProxy must be closed immediately after copying bytes", fakeProxy.closed)
        assertNotNull("Expected savedFile but got error: ${saveError?.message}\n${saveError?.cause?.stackTraceToString()}", savedFile)
        assertTrue(savedFile!!.exists())
        assertArrayEquals(sampleBytes, savedFile.readBytes())

        val metaFile = File(SaveMediaWorker.getPendingSavesDir(app), "$captureId.meta.json")
        assertTrue(metaFile.exists())
        val parsedMeta = PendingPhotoMetadata.fromJsonString(metaFile.readText(Charsets.UTF_8))
        assertEquals(90, parsedMeta.rotationDegrees)
        assertEquals("StuDO_test_001.jpg", parsedMeta.fileName)

        val workInfos = WorkManager.getInstance(app)
            .getWorkInfosByTag(SaveMediaWorker.TAG_PHOTO_SAVE)
            .get()
        assertEquals(1, workInfos.size)
        assertTrue(workInfos.first().tags.contains(SaveMediaWorker.TAG_PHOTO_SAVE))
        assertTrue(
            workInfos.first().state == WorkInfo.State.ENQUEUED ||
                workInfos.first().state == WorkInfo.State.RUNNING ||
                workInfos.first().state == WorkInfo.State.SUCCEEDED
        )
    }

    @Test
    fun `SaveMediaWorker fails gracefully and releases save token when recovery file is missing`() = runBlocking {
        val token = AppCaptureSaveCoordinator.beginExternalSave()
        var errorReported = false
        PendingSaveCallbackRegistry.put(
            "missing_cap",
            PendingSaveCallbackRegistry.LiveCaptureContext(
                saveToken = token,
                onError = { errorReported = true }
            )
        )

        val worker = TestListenableWorkerBuilder<SaveMediaWorker>(app)
            .setInputData(
                workDataOf(
                    SaveMediaWorker.KEY_ACTION to SaveMediaWorker.ACTION_SAVE_PHOTO,
                    SaveMediaWorker.KEY_CAPTURE_ID to "missing_cap",
                    SaveMediaWorker.KEY_JPEG_PATH to File(app.cacheDir, "pending_saves/missing_cap.jpg").absolutePath
                )
            )
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.failure(), result)
        assertTrue(errorReported)
        assertFalse(AppCaptureSaveCoordinator.hasPendingSaves())
    }

    @Test
    fun `shouldKeepScreenOn covers video timelapse and explicit wake setting`() {
        assertFalse(MainActivity.shouldKeepScreenOn(CameraUiState(isKeepScreenAwakeEnabled = false)))
        assertTrue(MainActivity.shouldKeepScreenOn(CameraUiState(isKeepScreenAwakeEnabled = false, isRecordingVideo = true)))
        assertTrue(MainActivity.shouldKeepScreenOn(CameraUiState(isKeepScreenAwakeEnabled = false, isTimelapseRecording = true)))
        assertTrue(MainActivity.shouldKeepScreenOn(CameraUiState(isKeepScreenAwakeEnabled = true)))

        assertTrue(MainActivity.VIDEO_INTERRUPTION_ACTIONS.contains(Intent.ACTION_SCREEN_OFF))
        assertTrue(MainActivity.VIDEO_INTERRUPTION_ACTIONS.contains(Intent.ACTION_SHUTDOWN))
        assertTrue(MainActivity.VIDEO_INTERRUPTION_ACTIONS.contains(Intent.ACTION_BATTERY_LOW))
    }

    @Test
    fun `MainActivity registers interruption receiver and starts foreground service on stop with pending save`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        var token: com.example.data.AppCaptureSaveCoordinator.SaveToken? = null
        try {
            val shadowApp = Shadows.shadowOf(app)

            val hasRegisteredReceiver = shadowApp.registeredReceivers.any { wrapper ->
                val filter = wrapper.intentFilter
                filter.hasAction(Intent.ACTION_SCREEN_OFF) &&
                    filter.hasAction(Intent.ACTION_SHUTDOWN) &&
                    filter.hasAction(Intent.ACTION_BATTERY_LOW)
            }
            assertTrue("MainActivity must register screen-off/shutdown/low-battery receiver", hasRegisteredReceiver)

            token = AppCaptureSaveCoordinator.beginExternalSave()
            controller.pause().stop()
            val startedService = shadowApp.nextStartedService
            assertNotNull(startedService)
            assertEquals(CaptureSaveForegroundService::class.java.name, startedService!!.component?.className)
        } finally {
            token?.let { AppCaptureSaveCoordinator.completeExternalSave(it) }
            (activity.window?.decorView as? android.view.ViewGroup)?.removeAllViews()
            controller.destroy()
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        assertFalse(activity.isDestroyed.not())
    }

    private class FakeJpegImageProxy(
        private val bytes: ByteArray,
        private val rotation: Int
    ) : ImageProxy {
        var closed = false
        private val backingBuffer: ByteBuffer = ByteBuffer.wrap(bytes)
        private val singlePlane = object : ImageProxy.PlaneProxy {
            override fun getRowStride(): Int = bytes.size
            override fun getPixelStride(): Int = 1
            override fun getBuffer(): ByteBuffer = backingBuffer
        }

        override fun close() {
            closed = true
        }

        override fun getCropRect(): Rect = Rect(0, 0, 100, 100)
        override fun setCropRect(rect: Rect?) {}
        override fun getFormat(): Int = ImageFormat.JPEG
        override fun getHeight(): Int = 100
        override fun getWidth(): Int = 100
        override fun getPlanes(): Array<ImageProxy.PlaneProxy> = arrayOf(singlePlane)

        override fun getImageInfo(): ImageInfo = object : ImageInfo {
            override fun getTagBundle(): androidx.camera.core.impl.TagBundle =
                androidx.camera.core.impl.TagBundle.emptyBundle()
            override fun getTimestamp(): Long = 123456L
            override fun getRotationDegrees(): Int = rotation
            override fun populateExifData(exifBuilder: ExifData.Builder) {}
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getImage(): android.media.Image? = null
    }
}
