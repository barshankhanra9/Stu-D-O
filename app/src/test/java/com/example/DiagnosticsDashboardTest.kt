package com.example

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.util.Range
import android.util.Size
import android.util.SizeF
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.example.data.CameraCapabilityDetector
import com.example.data.CameraSensorCapability
import com.example.data.DiagnosticEngineBadge
import com.example.data.DiagnosticPillStatus
import com.example.data.DiagnosticsDashboardData
import com.example.data.DeviceOverviewTelemetry
import com.example.data.FeatureHealthRow
import com.example.data.LensExtensionSupport
import com.example.data.MotionSensorEntry
import com.example.data.MotionSensorTelemetry
import com.example.data.ProControlHealthFlag
import com.example.data.ResolutionCaptureRecord
import com.example.model.PhotoResolution
import com.example.model.ProCameraCapabilities
import com.example.ui.components.CameraDiagnosticsDialog
import com.example.ui.theme.StuDOTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagnosticsDashboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildSyntheticDashboard(): DiagnosticsDashboardData {
        val backCam = CameraSensorCapability(
            cameraId = "0",
            facing = "Back (World)",
            hardwareLevel = "LEVEL_3",
            pixelArraySize = Size(4080, 3072),
            activeArraySize = Rect(0, 0, 4080, 3072),
            isUltraHighResolutionSupported = false,
            standardJpegSizes = listOf(Size(4080, 3072), Size(1920, 1080)),
            maxResolutionJpegSizes = emptyList(),
            highResolutionJpegSizes = listOf(Size(4080, 3072)),
            standardRawSizes = listOf(Size(4080, 3072)),
            maxResolutionRawSizes = emptyList(),
            isRawSupported = true,
            physicalCameraIds = listOf("2", "3"),
            maxJpegMegapixels = 12.5,
            standardMaxJpegMegapixels = 12.5,
            recommendedUhrSize = null,
            hasMaxResolutionMap = false,
            capabilitiesList = listOf("BACKWARD_COMPATIBLE", "MANUAL_SENSOR", "RAW"),
            proCapabilities = ProCameraCapabilities(
                isProSupported = true,
                minIso = 50,
                maxIso = 6400,
                minShutterNanos = 100_000L,
                maxShutterNanos = 8_000_000_000L,
                maxFocusDistance = 10.0f,
                isManualFocusSupported = true,
                minEv = -6,
                maxEv = 6,
                evStep = 0.5f
            ),
            isOisSupported = true,
            oisModesList = listOf("OIS ON"),
            isVideoStabilizationSupported = true,
            eisModesList = listOf("EIS ON"),
            availableFocalLengths = listOf(4.74f),
            availableApertures = listOf(1.8f),
            minimumFocusDistance = 10.0f,
            sensorPhysicalSizeMm = SizeF(6.4f, 4.8f),
            zoomRatioRange = Range(0.5f, 10.0f),
            isManualSensorSupported = true,
            isManualPostProcessingSupported = true,
            hasIsoRange = true,
            hasExposureTimeRange = true,
            hasAeCompensationRange = true,
            availableAwbModesCount = 6,
            isDepthOutputSupported = true
        )
        val frontCam = CameraSensorCapability(
            cameraId = "1",
            facing = "Front (Selfie)",
            hardwareLevel = "LIMITED",
            pixelArraySize = Size(3264, 2448),
            activeArraySize = Rect(0, 0, 3264, 2448),
            isUltraHighResolutionSupported = false,
            standardJpegSizes = listOf(Size(3264, 2448)),
            maxResolutionJpegSizes = emptyList(),
            highResolutionJpegSizes = emptyList(),
            standardRawSizes = emptyList(),
            maxResolutionRawSizes = emptyList(),
            isRawSupported = false,
            physicalCameraIds = emptyList(),
            maxJpegMegapixels = 8.0,
            standardMaxJpegMegapixels = 8.0,
            recommendedUhrSize = null,
            availableFocalLengths = listOf(2.8f),
            availableApertures = listOf(2.2f),
            minimumFocusDistance = 0f,
            isManualSensorSupported = false,
            isManualPostProcessingSupported = false
        )

        return DiagnosticsDashboardData(
            generatedTimestampMs = 1_700_000_000_000L,
            activeCameraId = "0",
            deviceOverview = DeviceOverviewTelemetry(
                manufacturer = "ProbeManufacturer",
                model = "Flagship Telemetry Unit",
                device = "telemetry_dev",
                hardware = "qcom_soc",
                androidRelease = "15",
                sdkInt = 35,
                totalLogicalCameras = 2,
                totalPhysicalCameras = 2,
                cameraIds = listOf("0", "1"),
                activeOemEngineName = "Universal Android Engine",
                oemModeName = "Automatic",
                coreEngines = listOf(
                    DiagnosticEngineBadge("OpenCV Stitcher", DiagnosticPillStatus.SUPPORTED, "SUPPORTED", "Initialized"),
                    DiagnosticEngineBadge("CameraX Provider", DiagnosticPillStatus.NATIVE_HARDWARE, "NATIVE HARDWARE", "2 HAL nodes"),
                    DiagnosticEngineBadge("ExtensionsManager", DiagnosticPillStatus.FALLBACK_ACTIVE, "FALLBACK ACTIVE", "Software pass")
                )
            ),
            featureHealthMatrix = listOf(
                FeatureHealthRow("standard_hires", "Standard & Hi-Res Capture", DiagnosticPillStatus.NATIVE_HARDWARE, "NATIVE HARDWARE", "MINIMIZE_LATENCY active"),
                FeatureHealthRow("hdr_mode", "HDR Mode", DiagnosticPillStatus.FALLBACK_ACTIVE, "FALLBACK ACTIVE", "Software HDR Tone-Mapping active"),
                FeatureHealthRow("raw_dng", "RAW / DNG Capture", DiagnosticPillStatus.SUPPORTED, "SUPPORTED", "4080×3072 RAW_SENSOR"),
                FeatureHealthRow(
                    id = "pro_manual",
                    title = "Pro Manual Controls",
                    status = DiagnosticPillStatus.NATIVE_HARDWARE,
                    pillLabel = "NATIVE HARDWARE",
                    explanation = "All manual controls active",
                    subFlags = listOf(
                        ProControlHealthFlag("ISO", true, "50–6400"),
                        ProControlHealthFlag("Shutter", true, "Manual Range"),
                        ProControlHealthFlag("Manual Focus", true, "10.0D max"),
                        ProControlHealthFlag("White Balance", true, "6 AWB modes")
                    )
                )
            ),
            cameras = listOf(backCam, frontCam),
            lensExtensionMap = mapOf(
                "0" to LensExtensionSupport("0", false, true, false, true),
                "1" to LensExtensionSupport("1", false, false, false, false)
            ),
            motionSensors = MotionSensorTelemetry(
                activeTrackingSource = "Quaternion Rotation Vector",
                status = DiagnosticPillStatus.NATIVE_HARDWARE,
                sensors = listOf(
                    MotionSensorEntry("TYPE_ROTATION_VECTOR", true, "RotVec IMU", "Bosch"),
                    MotionSensorEntry("TYPE_GYROSCOPE", true, "Gyro IMU", "Bosch")
                )
            ),
            captureVerificationMap = emptyMap(),
            shutterRecords = listOf(
                ResolutionCaptureRecord(
                    selectedResolution = PhotoResolution.MAX,
                    selectedResolutionName = "Maximum Quality",
                    configuredSize = Size(4080, 3072),
                    savedWidth = 4080,
                    savedHeight = 3072,
                    savedMegapixels = 12.53,
                    fileSizeBytes = 4_200_000L,
                    isSuccess = true,
                    capturePath = "Camera2 High-Res Stall (Camera 0, Back)",
                    fallbackDetails = null
                )
            ),
            plainTextReport = "SYNTHETIC_REPORT_PAYLOAD"
        )
    }

    @Test
    fun `runtime hardware and sensor probe builds structured dashboard snapshot without errors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val detector = CameraCapabilityDetector(context)
        val snapshot = detector.buildImmediateDashboardSnapshot()

        assertNotNull(snapshot.deviceOverview)
        assertTrue(snapshot.featureHealthMatrix.size == 7)
        assertTrue(snapshot.motionSensors.sensors.size == 4)
        assertTrue(snapshot.plainTextReport.contains("FEATURE HEALTH & ACTIVE FALLBACK MATRIX"))
    }

    @Test
    fun `liquid glass diagnostics dashboard switches lenses and copies report to clipboard`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val synthetic = buildSyntheticDashboard()
        var dismissed = false

        composeRule.setContent {
            StuDOTheme {
                CameraDiagnosticsDialog(
                    reportText = synthetic.plainTextReport,
                    dashboardData = synthetic,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("diagnostics_dashboard_root").assertIsDisplayed()
        composeRule.onNodeWithText("CAMERA DIAGNOSTICS").assertIsDisplayed()
        composeRule.onNodeWithText("ProbeManufacturer Flagship Telemetry Unit").assertIsDisplayed()

        // Switch to CAMERA 1 • FRONT inside the lens inspector
        composeRule.onNodeWithTag("diagnostics_lazy_list").performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostics_lens_tab_1")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Front (Selfie)").assertIsDisplayed()

        // Scroll to last item (shutter verification log), which also brings bottom of Camera 1 inspector into view
        composeRule.onNodeWithTag("diagnostics_lazy_list").performScrollToIndex(3)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("RAW_SENSOR: Not advertised on Camera 1").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_shutter_log_card")
            .assertIsDisplayed()

        // Copy diagnostic report exports plain-text report to ClipboardManager
        composeRule.onNodeWithTag("diagnostics_copy_button").performClick()
        composeRule.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("SYNTHETIC_REPORT_PAYLOAD", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Close button triggers onDismiss
        composeRule.onNodeWithTag("diagnostics_close_button").performClick()
        assertTrue(dismissed)
    }
}
