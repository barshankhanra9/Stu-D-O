package com.example.data

import android.util.Size

enum class DiagnosticPillStatus {
    NATIVE_HARDWARE,
    SUPPORTED,
    FALLBACK_ACTIVE,
    UNSUPPORTED
}

data class DiagnosticEngineBadge(
    val name: String,
    val status: DiagnosticPillStatus,
    val pillLabel: String,
    val detail: String
)

data class ProControlHealthFlag(
    val label: String,
    val isSupported: Boolean,
    val detail: String
)

data class FeatureHealthRow(
    val id: String,
    val title: String,
    val status: DiagnosticPillStatus,
    val pillLabel: String,
    val explanation: String,
    val subFlags: List<ProControlHealthFlag> = emptyList()
)

data class MotionSensorEntry(
    val sensorTypeName: String,
    val isAvailable: Boolean,
    val hardwareName: String?,
    val vendor: String?,
    val maxRange: Float? = null
)

data class MotionSensorTelemetry(
    val activeTrackingSource: String,
    val status: DiagnosticPillStatus,
    val sensors: List<MotionSensorEntry>
)

data class DeviceOverviewTelemetry(
    val manufacturer: String,
    val model: String,
    val device: String,
    val hardware: String,
    val androidRelease: String,
    val sdkInt: Int,
    val totalLogicalCameras: Int,
    val totalPhysicalCameras: Int,
    val cameraIds: List<String>,
    val activeOemEngineName: String,
    val oemModeName: String,
    val coreEngines: List<DiagnosticEngineBadge>
)

data class LensExtensionSupport(
    val cameraId: String,
    val isHdrExtensionAvailable: Boolean?,
    val isBokehExtensionAvailable: Boolean?,
    val isNightExtensionAvailable: Boolean?,
    val isZslSupported: Boolean?
)

data class ResolutionBadgeEntry(
    val width: Int,
    val height: Int,
    val megapixels: Double,
    val category: String
)

data class DiagnosticsDashboardData(
    val generatedTimestampMs: Long,
    val activeCameraId: String?,
    val deviceOverview: DeviceOverviewTelemetry,
    val featureHealthMatrix: List<FeatureHealthRow>,
    val cameras: List<CameraSensorCapability>,
    val lensExtensionMap: Map<String, LensExtensionSupport>,
    val motionSensors: MotionSensorTelemetry,
    val captureVerificationMap: Map<String, CaptureTestResult>,
    val shutterRecords: List<ResolutionCaptureRecord>,
    val plainTextReport: String
)
