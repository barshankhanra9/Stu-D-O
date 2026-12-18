package com.example.data

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.example.mode.OpenCvRuntime
import com.example.model.CapturePriority
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

data class PhysicalCameraSubSensor(
    val physicalId: String,
    val pixelArraySize: Size?,
    val activeArraySize: Rect?,
    val standardJpegSizes: List<Size>,
    val highResolutionJpegSizes: List<Size>,
    val maxResolutionJpegSizes: List<Size>,
    val standardRawSizes: List<Size>,
    val maxResolutionRawSizes: List<Size>,
    val isUhrSupported: Boolean,
    val availableFocalLengths: List<Float> = emptyList(),
    val availableApertures: List<Float> = emptyList(),
    val minimumFocusDistance: Float = 0f,
    val sensorPhysicalSizeMm: android.util.SizeF? = null,
    val zoomRatioRange: Range<Float>? = null,
    val maxDigitalZoom: Float = 1f,
    val proCapabilities: com.example.model.ProCameraCapabilities = com.example.model.ProCameraCapabilities(),
    val isDepthOutputSupported: Boolean = false,
    val depth16Sizes: List<Size> = emptyList(),
    val depthPointCloudSizes: List<Size> = emptyList()
) {
    val primaryFocalLengthMm: Float?
        get() = availableFocalLengths.firstOrNull { it.isFinite() && it > 0f }
}

data class CameraSensorCapability(
    val cameraId: String,
    val facing: String,
    val facingInt: Int = CameraCharacteristics.LENS_FACING_BACK,
    val hardwareLevel: String,
    val pixelArraySize: Size?,
    val activeArraySize: Rect? = null,
    val isUltraHighResolutionSupported: Boolean,
    val standardJpegSizes: List<Size>,
    val maxResolutionJpegSizes: List<Size>,
    val highResolutionJpegSizes: List<Size>,
    val standardRawSizes: List<Size>,
    val maxResolutionRawSizes: List<Size>,
    val isRawSupported: Boolean,
    val physicalCameraIds: List<String>,
    val physicalCameras: List<PhysicalCameraSubSensor> = emptyList(),
    val maxJpegMegapixels: Double,
    val standardMaxJpegMegapixels: Double,
    val recommendedUhrSize: Size?,
    val hasMaxResolutionMap: Boolean = false,
    val capabilitiesList: List<String> = emptyList(),
    val highestGenuineJpegSize: Size = standardJpegSizes.firstOrNull() ?: Size(0, 0),
    val isHighestGenuineStallStream: Boolean = false,
    val allGenuineJpegSizes: List<Size> = emptyList(),
    val proCapabilities: com.example.model.ProCameraCapabilities = com.example.model.ProCameraCapabilities(),
    val supportedVideoQualities: List<VideoQualityOption> = emptyList(),
    val supportedVideoFps: List<VideoFpsOption> = emptyList(),
    val supportedFpsPerQuality: Map<VideoQualityOption, List<VideoFpsOption>> = emptyMap(),
    val supportedVideoCodecs: List<com.example.model.VideoCodecOption> = emptyList(),
    val supportedVideoAspectRatios: List<com.example.model.CaptureAspectRatio> = emptyList(),
    val isVideoRecordingSupported: Boolean = false,
    val isVideoStabilizationSupported: Boolean = false,
    val isOisSupported: Boolean = false,
    val eisModesList: List<String> = emptyList(),
    val oisModesList: List<String> = emptyList(),
    val targetFpsRanges: List<Range<Int>> = emptyList(),
    val highSpeedVideoFpsRanges: List<Range<Int>> = emptyList(),
    val highSpeedVideoSizes: List<Size> = emptyList(),
    val supportedSlowMotionFps: List<Int> = listOf(60),
    val availableFocalLengths: List<Float> = emptyList(),
    val availableApertures: List<Float> = emptyList(),
    val minimumFocusDistance: Float = 0f,
    val sensorPhysicalSizeMm: android.util.SizeF? = null,
    val zoomRatioRange: Range<Float>? = null,
    val maxDigitalZoom: Float = 1f,
    val isManualSensorSupported: Boolean = false,
    val isManualPostProcessingSupported: Boolean = false,
    val hasIsoRange: Boolean = false,
    val hasExposureTimeRange: Boolean = false,
    val hasAeCompensationRange: Boolean = false,
    val availableAwbModesCount: Int = 0,
    val isDepthOutputSupported: Boolean = false,
    val depth16Sizes: List<Size> = emptyList(),
    val depthPointCloudSizes: List<Size> = emptyList()
) {
    val primaryFocalLengthMm: Float?
        get() = availableFocalLengths.firstOrNull { it.isFinite() && it > 0f }

    val primaryApertureF: Float?
        get() = availableApertures.firstOrNull { it.isFinite() && it > 0f }

    val maxGenuineJpegMegapixels: Double
        get() = (highestGenuineJpegSize.width.toDouble() * highestGenuineJpegSize.height.toDouble()) / 1_000_000.0

    fun getSupportedFpsForQuality(quality: VideoQualityOption): List<VideoFpsOption> {
        return supportedFpsPerQuality[quality] ?: supportedVideoFps
    }

    fun getDynamicResolutionOptions(): List<com.example.model.DynamicResolutionOption> {
        val options = mutableListOf<com.example.model.DynamicResolutionOption>()
        val allSizes = (highResolutionJpegSizes + standardJpegSizes).distinct()
            .sortedByDescending { it.width.toLong() * it.height.toLong() }

        if (allSizes.isEmpty()) {
            val fallback = pixelArraySize?.takeIf { it.width > 0 && it.height > 0 } ?: return emptyList()
            return listOf(
                com.example.model.DynamicResolutionOption(
                    resolution = com.example.model.PhotoResolution.MAX,
                    title = "Maximum Quality",
                    size = fallback,
                    description = "Hardware sensor native output"
                )
            )
        }

        // 1. ULTRA_RES: Only if hardware HAL advertises unbinned mode (API 31+ UHR)
        if (isUltraHighResolutionSupported && recommendedUhrSize != null &&
            maxResolutionJpegSizes.contains(recommendedUhrSize)) {
            val uhrMp = (recommendedUhrSize.width.toDouble() * recommendedUhrSize.height.toDouble()) / 1_000_000.0
            options.add(
                com.example.model.DynamicResolutionOption(
                    resolution = com.example.model.PhotoResolution.ULTRA_RES,
                    title = "Ultra High Resolution",
                    size = recommendedUhrSize,
                    isStallStream = false,
                    description = "Hardware unbinned sensor mode (${String.format(Locale.US, "%.1f", uhrMp)} MP)"
                )
            )
        }

        // 2. MAX (Maximum Quality): Highest genuine supported resolution
        val maxSize = allSizes.first()
        val isMaxStall = highResolutionJpegSizes.contains(maxSize) && !standardJpegSizes.contains(maxSize)
        val maxMp = (maxSize.width.toDouble() * maxSize.height.toDouble()) / 1_000_000.0
        val maxAspect = if (Math.abs((maxSize.width.toDouble() / maxSize.height) - (4.0 / 3.0)) < 0.05) "4:3 Native" else "${maxSize.width}:${maxSize.height}"
        val stallNote = if (isMaxStall) " (High-res stall stream)" else ""
        options.add(
            com.example.model.DynamicResolutionOption(
                resolution = com.example.model.PhotoResolution.MAX,
                title = "Maximum Quality",
                size = maxSize,
                isStallStream = isMaxStall,
                description = "$maxAspect active-array sensor output for maximum detail and clarity$stallNote"
            )
        )

        // 3. HIGH_12MP (High Quality): Distinct second tier (~50-85% area or distinct intermediate size)
        val distinctSizesBelowMax = allSizes.filter { it.width * it.height < maxSize.width * maxSize.height }
        val highSize = distinctSizesBelowMax.firstOrNull { size ->
            val areaRatio = (size.width.toDouble() * size.height) / (maxSize.width.toDouble() * maxSize.height)
            areaRatio in 0.5..0.85
        } ?: distinctSizesBelowMax.firstOrNull() ?: maxSize

        if (highSize != maxSize) {
            val highMp = (highSize.width.toDouble() * highSize.height.toDouble()) / 1_000_000.0
            options.add(
                com.example.model.DynamicResolutionOption(
                    resolution = com.example.model.PhotoResolution.HIGH_12MP,
                    title = "High Quality",
                    size = highSize,
                    isStallStream = highResolutionJpegSizes.contains(highSize),
                    description = "Balanced sharpness (${String.format(Locale.US, "%.1f", highMp)} MP) with standard capture latency"
                )
            )
        }

        // 4. STANDARD_8MP (Standard / Efficient): Distinct third tier (~2-4 MP or ~25-45% area)
        val standardSize = distinctSizesBelowMax.filter { it.width * it.height < highSize.width * highSize.height }
            .minByOrNull { size ->
                val mp = (size.width.toDouble() * size.height) / 1_000_000.0
                Math.abs(mp - 2.5)
            } ?: distinctSizesBelowMax.lastOrNull() ?: highSize

        if (standardSize != highSize && standardSize != maxSize) {
            val stdMp = (standardSize.width.toDouble() * standardSize.height.toDouble()) / 1_000_000.0
            options.add(
                com.example.model.DynamicResolutionOption(
                    resolution = com.example.model.PhotoResolution.STANDARD_8MP,
                    title = "Standard (Efficient)",
                    size = standardSize,
                    isStallStream = highResolutionJpegSizes.contains(standardSize),
                    description = "Compact ${String.format(Locale.US, "%.1f", stdMp)} MP output for fast processing and minimal storage"
                )
            )
        }

        return options
    }

    fun resolveCaptureResolution(
        resolutionTier: com.example.model.PhotoResolution,
        aspectRatio: com.example.model.CaptureAspectRatio,
        fullScreenAspectRatio: Float = 9f / 20f
    ): ResolvedCapturePlan {
        val standardAndHigh = (highResolutionJpegSizes + standardJpegSizes)
            .filter { it.width > 0 && it.height > 0 }
        val fallbackPool = if (standardAndHigh.isNotEmpty()) {
            standardAndHigh
        } else {
            listOfNotNull(pixelArraySize?.takeIf { it.width > 0 && it.height > 0 })
        }
        return resolveCaptureResolutionPlan(
            allStandardAndHighSizes = fallbackPool,
            maxResolutionSizes = maxResolutionJpegSizes,
            isUhrSupported = isUltraHighResolutionSupported,
            recommendedUhrSize = recommendedUhrSize,
            resolutionTier = resolutionTier,
            aspectRatio = aspectRatio,
            fullScreenAspectRatio = fullScreenAspectRatio
        )
    }
}

data class ResolvedCapturePlan(
    val bindSize: Size,
    val bindAspectRatio: com.example.model.CaptureAspectRatio,
    val expectedOutputSize: Size,
    val expectedOutputMegapixels: Double,
    val needsCrop: Boolean
)

/**
 * Dynamically selects the highest hardware JPEG output size matching the active [aspectRatio] and
 * [resolutionTier], preventing 16:9 or FULL captures from dropping down to ~2MP streams when
 * higher-resolution hardware streams exist.
 *
 * - 4:3: Highest 4:3 size for tier (e.g. 4080x3072 = 12.5MP for MAX).
 * - 16:9: Highest 16:9 hardware size for tier (e.g. 4080x2296 = 9.4MP or 3840x2160 = 8.3MP);
 *   never selects 1080p unless STANDARD_8MP is active. If the HAL lacks any >3.5MP 16:9 size
 *   while offering high-res 4:3, binds max 4:3 and crops cleanly to 16:9.
 * - 1:1: Highest 1:1 hardware size (e.g. 3072x3072 = 9.4MP) when comparable to a 4:3 square crop,
 *   or binds 4:3 and center-crops to square (~9.4MP).
 * - FULL: Always binds 4:3 sensor resolution (e.g. 4080x3072) and crops cleanly to match
 *   [fullScreenAspectRatio] (yielding e.g. 4080x1836 = ~7.5MP instead of a low-res display stream).
 */
fun resolveCaptureResolutionPlan(
    allStandardAndHighSizes: List<Size>,
    maxResolutionSizes: List<Size> = emptyList(),
    isUhrSupported: Boolean = false,
    recommendedUhrSize: Size? = null,
    resolutionTier: com.example.model.PhotoResolution,
    aspectRatio: com.example.model.CaptureAspectRatio,
    fullScreenAspectRatio: Float = 9f / 20f
): ResolvedCapturePlan {
    val sortedAll = allStandardAndHighSizes
        .filter { it.width > 0 && it.height > 0 }
        .distinctBy { it.width to it.height }
        .sortedByDescending { it.width.toLong() * it.height.toLong() }

    fun matchesAspect(size: Size, targetRatio: Double, tolerance: Double): Boolean {
        val longSide = maxOf(size.width, size.height).toDouble()
        val shortSide = minOf(size.width, size.height).toDouble()
        if (shortSide <= 0.0) return false
        return kotlin.math.abs((longSide / shortSide) - targetRatio) <= tolerance
    }

    fun areaOf(size: Size): Long = size.width.toLong() * size.height.toLong()
    fun mpOf(size: Size): Double = areaOf(size).toDouble() / 1_000_000.0

    fun computeCroppedOutput(bindSize: Size): Pair<Size, Boolean> {
        val rect = com.example.util.AspectRatioCropUtil.computeCenterCropRect(
            width = bindSize.width,
            height = bindSize.height,
            aspectRatio = aspectRatio,
            fullScreenAspectRatio = fullScreenAspectRatio
        )
        return if (rect != null) {
            Size(rect.width(), rect.height()) to true
        } else {
            bindSize to false
        }
    }

    if (resolutionTier == com.example.model.PhotoResolution.ULTRA_RES &&
        isUhrSupported &&
        recommendedUhrSize != null &&
        recommendedUhrSize.width > 0 &&
        recommendedUhrSize.height > 0 &&
        (maxResolutionSizes.isEmpty() || maxResolutionSizes.contains(recommendedUhrSize))
    ) {
        val (outSize, needsCrop) = computeCroppedOutput(recommendedUhrSize)
        return ResolvedCapturePlan(
            bindSize = recommendedUhrSize,
            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
            expectedOutputSize = outSize,
            expectedOutputMegapixels = mpOf(outSize),
            needsCrop = needsCrop
        )
    }

    if (sortedAll.isEmpty()) {
        val default43 = when (resolutionTier) {
            com.example.model.PhotoResolution.STANDARD_8MP -> Size(1920, 1440)
            com.example.model.PhotoResolution.HIGH_12MP -> Size(3264, 2448)
            else -> Size(4080, 3072)
        }
        val (outSize, needsCrop) = computeCroppedOutput(default43)
        return ResolvedCapturePlan(
            bindSize = default43,
            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
            expectedOutputSize = outSize,
            expectedOutputMegapixels = mpOf(outSize),
            needsCrop = needsCrop
        )
    }

    val ratio43Sizes = sortedAll.filter { matchesAspect(it, 4.0 / 3.0, 0.06) }
    val base43Pool = ratio43Sizes.ifEmpty { sortedAll }
    val max43Size = base43Pool.first()

    fun select43ForTier(): Size {
        return when (resolutionTier) {
            com.example.model.PhotoResolution.ULTRA_RES,
            com.example.model.PhotoResolution.MAX -> max43Size
            com.example.model.PhotoResolution.HIGH_12MP -> {
                val maxArea = areaOf(max43Size).toDouble().coerceAtLeast(1.0)
                val highMid = base43Pool.filter { areaOf(it) < areaOf(max43Size) }
                    .firstOrNull {
                        val areaRatio = areaOf(it).toDouble() / maxArea
                        val mp = mpOf(it)
                        areaRatio in 0.50..0.88 && (mp >= 4.0 || mpOf(max43Size) < 4.5)
                    }
                highMid ?: max43Size
            }
            com.example.model.PhotoResolution.STANDARD_8MP -> {
                val belowMax = base43Pool.filter { areaOf(it) < areaOf(max43Size) }
                belowMax.minByOrNull { kotlin.math.abs(mpOf(it) - 2.4) } ?: max43Size
            }
        }
    }

    return when (aspectRatio) {
        com.example.model.CaptureAspectRatio.RATIO_4_3 -> {
            val bind = select43ForTier()
            val (outSize, needsCrop) = computeCroppedOutput(bind)
            ResolvedCapturePlan(
                bindSize = bind,
                bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                expectedOutputSize = outSize,
                expectedOutputMegapixels = mpOf(outSize),
                needsCrop = needsCrop
            )
        }

        com.example.model.CaptureAspectRatio.RATIO_FULL -> {
            // FULL always binds full 4:3 sensor resolution (scaled per tier) and crops cleanly to display aspect (~7.5MP at 12.5MP)
            val bind = select43ForTier()
            val (outSize, needsCrop) = computeCroppedOutput(bind)
            ResolvedCapturePlan(
                bindSize = bind,
                bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                expectedOutputSize = outSize,
                expectedOutputMegapixels = mpOf(outSize),
                needsCrop = needsCrop
            )
        }

        com.example.model.CaptureAspectRatio.RATIO_16_9 -> {
            val ratio169Sizes = sortedAll.filter { matchesAspect(it, 16.0 / 9.0, 0.065) }
            val max169 = ratio169Sizes.firstOrNull()
            val canUseNative169 = max169 != null && (mpOf(max169) >= 3.5 || mpOf(max43Size) < 4.5)
            when (resolutionTier) {
                com.example.model.PhotoResolution.STANDARD_8MP -> {
                    if (ratio169Sizes.isNotEmpty()) {
                        val std169 = ratio169Sizes.minByOrNull { kotlin.math.abs(mpOf(it) - 2.1) }!!
                        val (outSize, needsCrop) = computeCroppedOutput(std169)
                        ResolvedCapturePlan(
                            bindSize = std169,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_16_9,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = select43ForTier()
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }

                com.example.model.PhotoResolution.HIGH_12MP -> {
                    if (canUseNative169 && max169 != null) {
                        val maxArea = areaOf(max169).toDouble().coerceAtLeast(1.0)
                        val high169 = ratio169Sizes
                            .filter { areaOf(it) < areaOf(max169) && mpOf(it) >= 3.5 }
                            .firstOrNull { (areaOf(it).toDouble() / maxArea) in 0.50..0.92 }
                            ?: max169
                        val (outSize, needsCrop) = computeCroppedOutput(high169)
                        ResolvedCapturePlan(
                            bindSize = high169,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_16_9,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = select43ForTier()
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }

                com.example.model.PhotoResolution.MAX,
                com.example.model.PhotoResolution.ULTRA_RES -> {
                    if (canUseNative169 && max169 != null) {
                        val (outSize, needsCrop) = computeCroppedOutput(max169)
                        ResolvedCapturePlan(
                            bindSize = max169,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_16_9,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = max43Size
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }
            }
        }

        com.example.model.CaptureAspectRatio.RATIO_1_1 -> {
            val ratio11Sizes = sortedAll.filter { matchesAspect(it, 1.0, 0.05) }
            val max43ShortSide = minOf(max43Size.width, max43Size.height).toDouble()
            val expected43SquareArea = max43ShortSide * max43ShortSide
            val max11 = ratio11Sizes.firstOrNull()
            val hasFullSquareHardware = max11 != null &&
                areaOf(max11).toDouble() >= expected43SquareArea * 0.70

            when (resolutionTier) {
                com.example.model.PhotoResolution.STANDARD_8MP -> {
                    val std11 = ratio11Sizes.minByOrNull { kotlin.math.abs(mpOf(it) - 2.2) }
                    if (std11 != null && mpOf(std11) <= 4.5) {
                        val (outSize, needsCrop) = computeCroppedOutput(std11)
                        ResolvedCapturePlan(
                            bindSize = std11,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_1_1,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = select43ForTier()
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }

                com.example.model.PhotoResolution.HIGH_12MP -> {
                    val high11 = if (hasFullSquareHardware && max11 != null) {
                        val maxArea = areaOf(max11).toDouble().coerceAtLeast(1.0)
                        ratio11Sizes
                            .filter { areaOf(it) < areaOf(max11) && mpOf(it) >= 3.5 }
                            .firstOrNull { (areaOf(it).toDouble() / maxArea) in 0.50..0.90 }
                            ?: max11
                    } else null
                    if (high11 != null) {
                        val (outSize, needsCrop) = computeCroppedOutput(high11)
                        ResolvedCapturePlan(
                            bindSize = high11,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_1_1,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = select43ForTier()
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }

                com.example.model.PhotoResolution.MAX,
                com.example.model.PhotoResolution.ULTRA_RES -> {
                    if (hasFullSquareHardware && max11 != null) {
                        val (outSize, needsCrop) = computeCroppedOutput(max11)
                        ResolvedCapturePlan(
                            bindSize = max11,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_1_1,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    } else {
                        val bind = max43Size
                        val (outSize, needsCrop) = computeCroppedOutput(bind)
                        ResolvedCapturePlan(
                            bindSize = bind,
                            bindAspectRatio = com.example.model.CaptureAspectRatio.RATIO_4_3,
                            expectedOutputSize = outSize,
                            expectedOutputMegapixels = mpOf(outSize),
                            needsCrop = needsCrop
                        )
                    }
                }
            }
        }
    }
}

data class ResolutionCaptureRecord(
    val selectedResolution: com.example.model.PhotoResolution,
    val selectedResolutionName: String,
    val configuredSize: Size?,
    val savedWidth: Int,
    val savedHeight: Int,
    val savedMegapixels: Double,
    val fileSizeBytes: Long,
    val isSuccess: Boolean,
    val capturePath: String,
    val fallbackDetails: String?,
    val timestamp: Long = System.currentTimeMillis()
)

data class CaptureTestResult(
    val isSuccess: Boolean,
    val details: String,
    val timestamp: Long = System.currentTimeMillis()
)

class CameraCapabilityDetector(private val context: Context) {

    private val captureTestResults = java.util.concurrent.ConcurrentHashMap<String, CaptureTestResult>()
    private val resolutionCaptureRecords = java.util.concurrent.CopyOnWriteArrayList<ResolutionCaptureRecord>()

    fun recordCaptureTestResult(cameraId: String, isSuccess: Boolean, details: String) {
        captureTestResults[cameraId] = CaptureTestResult(isSuccess, details)
    }

    fun getCaptureTestResult(cameraId: String): CaptureTestResult? = captureTestResults[cameraId]

    fun recordResolutionCapture(record: ResolutionCaptureRecord) {
        resolutionCaptureRecords.add(record)
    }

    fun recordResolutionCapture(
        cameraId: String,
        lensFacing: String,
        requestedResolution: com.example.model.PhotoResolution,
        targetDimensions: Size?,
        actualDimensions: Size,
        fileSizeBytes: Long,
        captureEngine: String,
        isFallback: Boolean
    ) {
        val mp = (actualDimensions.width.toDouble() * actualDimensions.height.toDouble()) / 1_000_000.0
        val fallbackNote = if (isFallback) "Target was ${targetDimensions?.width} × ${targetDimensions?.height}, actual output is ${actualDimensions.width} × ${actualDimensions.height}" else null
        recordResolutionCapture(
            ResolutionCaptureRecord(
                selectedResolution = requestedResolution,
                selectedResolutionName = requestedResolution.displayName,
                configuredSize = targetDimensions,
                savedWidth = actualDimensions.width,
                savedHeight = actualDimensions.height,
                savedMegapixels = mp,
                fileSizeBytes = fileSizeBytes,
                isSuccess = true,
                capturePath = "$captureEngine (Camera $cameraId, $lensFacing)",
                fallbackDetails = fallbackNote
            )
        )
    }

    fun getResolutionCaptureRecords(): List<ResolutionCaptureRecord> = resolutionCaptureRecords

    private val cameraManager by lazy {
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    }

    @Volatile
    private var cachedCameras: List<CameraSensorCapability>? = null

    private val cameraByIdCache = java.util.concurrent.ConcurrentHashMap<String, CameraSensorCapability>()

    fun detectAllCameras(forceRefresh: Boolean = false): List<CameraSensorCapability> {
        if (!forceRefresh) {
            cachedCameras?.let { return it }
        }
        val capabilities = mutableListOf<CameraSensorCapability>()
        try {
            val cameraIds = cameraManager.cameraIdList
            for (id in cameraIds) {
                try {
                    val characteristics = cameraManager.getCameraCharacteristics(id)
                    val cap = parseCharacteristics(id, characteristics)
                    capabilities.add(cap)
                    cameraByIdCache[id] = cap
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        val snapshot = capabilities.toList()
        if (snapshot.isNotEmpty()) {
            cachedCameras = snapshot
        }
        return snapshot
    }

    fun getCapabilityForCameraId(cameraId: String?): CameraSensorCapability? {
        if (cameraId.isNullOrBlank()) return null
        detectAllCameras().firstOrNull { it.cameraId == cameraId }?.let { return it }
        cameraByIdCache[cameraId]?.let { return it }
        return try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            parseCharacteristics(cameraId, chars).also { cap ->
                cameraByIdCache[cameraId] = cap
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getCapabilityForLens(isFrontCamera: Boolean): CameraSensorCapability? =
        getCapabilityForLens(isFrontCamera = isFrontCamera, selectedBackCameraId = null)

    fun getCapabilityForLens(
        isFrontCamera: Boolean,
        selectedBackCameraId: String? = null
    ): CameraSensorCapability? {
        if (!isFrontCamera && !selectedBackCameraId.isNullOrBlank()) {
            getCapabilityForCameraId(selectedBackCameraId)?.let { return it }
        }
        val targetFacing = if (isFrontCamera) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        val all = detectAllCameras()
        return all.firstOrNull {
            try {
                val chars = cameraManager.getCameraCharacteristics(it.cameraId)
                chars.get(CameraCharacteristics.LENS_FACING) == targetFacing
            } catch (_: Exception) {
                false
            }
        } ?: all.firstOrNull()
    }

    fun getFocalLengthForCameraId(cameraId: String): Float? {
        return try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.firstOrNull { it.isFinite() && it > 0f }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseCharacteristics(id: String, chars: CameraCharacteristics): CameraSensorCapability {
        val facingInt = chars.get(CameraCharacteristics.LENS_FACING) ?: -1
        val facing = when (facingInt) {
            CameraCharacteristics.LENS_FACING_BACK -> "Back (World)"
            CameraCharacteristics.LENS_FACING_FRONT -> "Front (Selfie)"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
            else -> "Unknown"
        }

        val hwLevelInt = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) ?: -1
        val hwLevel = when (hwLevelInt) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN ($hwLevelInt)"
        }

        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)

        // Parse capabilities list
        val availableCapabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val capNames = mutableListOf<String>()
        for (cap in availableCapabilities) {
            when (cap) {
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> capNames.add("BACKWARD_COMPATIBLE")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> capNames.add("MANUAL_SENSOR")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> capNames.add("MANUAL_POST_PROCESSING")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW -> capNames.add("RAW")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> capNames.add("PRIVATE_REPROCESSING")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> capNames.add("READ_SENSOR_SETTINGS")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> capNames.add("BURST_CAPTURE")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> capNames.add("YUV_REPROCESSING")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> capNames.add("DEPTH_OUTPUT")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> capNames.add("CONSTRAINED_HIGH_SPEED_VIDEO")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING -> capNames.add("MOTION_TRACKING")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> capNames.add("LOGICAL_MULTI_CAMERA")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> capNames.add("MONOCHROME")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA -> capNames.add("SECURE_IMAGE_DATA")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> capNames.add("SYSTEM_CAMERA")
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING -> capNames.add("OFFLINE_PROCESSING")
                14 -> capNames.add("ULTRA_HIGH_RESOLUTION_SENSOR")
                15 -> capNames.add("REMOSAIC_REPROCESSING")
                else -> capNames.add("CAP_$cap")
            }
        }

        // Check ultra high resolution sensor capability (API 31+)
        val isUhrSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            availableCapabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR)
        } else {
            false
        }

        // Standard Stream Configuration Map
        val standardMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val standardJpegSizes = standardMap?.getOutputSizes(ImageFormat.JPEG)?.toList() ?: emptyList()
        val standardRawSizes = standardMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList() ?: emptyList()
        val highResJpegSizes = standardMap?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList() ?: emptyList()
        val depth16Sizes = try {
            standardMap?.getOutputSizes(ImageFormat.DEPTH16)?.toList() ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        val depthPointCloudSizes = try {
            standardMap?.getOutputSizes(ImageFormat.DEPTH_POINT_CLOUD)?.toList() ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        val isDepthOutputSupported = availableCapabilities.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT
        ) || depth16Sizes.isNotEmpty()

        // Maximum Resolution Stream Configuration Map (API 31+)
        val maxResJpegSizes = mutableListOf<Size>()
        val maxResRawSizes = mutableListOf<Size>()
        var hasMaxResMap = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val maxMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
            if (maxMap != null) {
                hasMaxResMap = true
                maxMap.getOutputSizes(ImageFormat.JPEG)?.let { maxResJpegSizes.addAll(it) }
                maxMap.getOutputSizes(ImageFormat.RAW_SENSOR)?.let { maxResRawSizes.addAll(it) }
            }
        }

        val isRawSupported = standardRawSizes.isNotEmpty() || maxResRawSizes.isNotEmpty()

        // Physical IDs for logical cameras
        val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                chars.physicalCameraIds?.toList() ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }

        // Deep inspection of physical sub-cameras
        val physicalSubSensors = mutableListOf<PhysicalCameraSubSensor>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (physId in physicalIds) {
                try {
                    val physChars = cameraManager.getCameraCharacteristics(physId)
                    val pPixelArray = physChars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                    val pActiveArray = physChars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                    val pStandardMap = physChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val pStandardJpeg = pStandardMap?.getOutputSizes(ImageFormat.JPEG)?.toList() ?: emptyList()
                    val pStandardRaw = pStandardMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList() ?: emptyList()
                    val pHighResJpeg = pStandardMap?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList() ?: emptyList()

                    val pMaxResJpeg = mutableListOf<Size>()
                    val pMaxResRaw = mutableListOf<Size>()
                    var pUhrSupported = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val pCaps = physChars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
                        pUhrSupported = pCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR)
                        val pMaxMap = physChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                        pMaxMap?.getOutputSizes(ImageFormat.JPEG)?.let { pMaxResJpeg.addAll(it) }
                        pMaxMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.let { pMaxResRaw.addAll(it) }
                    }

                    val pFocalLengths = physChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.filter { it.isFinite() && it > 0f } ?: emptyList()
                    val pApertures = physChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                        ?.filter { it.isFinite() && it > 0f } ?: emptyList()
                    val pMinFocusDist = physChars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                    val pSensorPhysSize = physChars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                    val pZoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            physChars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                        } catch (_: Throwable) {
                            null
                        }
                    } else {
                        null
                    }
                    val pMaxDigitalZoom = physChars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
                    val pProCaps = parseProCapabilities(physChars)
                    val pCapsAll = physChars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
                    val pDepth16Sizes = try {
                        pStandardMap?.getOutputSizes(ImageFormat.DEPTH16)?.toList() ?: emptyList()
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val pDepthPointSizes = try {
                        pStandardMap?.getOutputSizes(ImageFormat.DEPTH_POINT_CLOUD)?.toList() ?: emptyList()
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val pDepthSupported = pCapsAll.contains(
                        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT
                    ) || pDepth16Sizes.isNotEmpty()

                    physicalSubSensors.add(
                        PhysicalCameraSubSensor(
                            physicalId = physId,
                            pixelArraySize = pPixelArray,
                            activeArraySize = pActiveArray,
                            standardJpegSizes = pStandardJpeg.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            highResolutionJpegSizes = pHighResJpeg.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            maxResolutionJpegSizes = pMaxResJpeg.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            standardRawSizes = pStandardRaw.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            maxResolutionRawSizes = pMaxResRaw.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            isUhrSupported = pUhrSupported,
                            availableFocalLengths = pFocalLengths,
                            availableApertures = pApertures,
                            minimumFocusDistance = pMinFocusDist,
                            sensorPhysicalSizeMm = pSensorPhysSize,
                            zoomRatioRange = pZoomRange,
                            maxDigitalZoom = pMaxDigitalZoom,
                            proCapabilities = pProCaps,
                            isDepthOutputSupported = pDepthSupported,
                            depth16Sizes = pDepth16Sizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
                            depthPointCloudSizes = pDepthPointSizes.sortedByDescending { it.width.toLong() * it.height.toLong() }
                        )
                    )
                } catch (_: Exception) {}
            }
        }

        // Calculate megapixels and highest genuine resolution across ALL supported JPEG outputs
        // (including high-resolution stall stream outputs like 4080x3072 on Moto G34!)
        val allGenuineJpeg = (highResJpegSizes + standardJpegSizes).distinct()
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
        val highestGenuineJpeg = allGenuineJpeg.firstOrNull() ?: pixelArray ?: Size(0, 0)
        val isHighestStall = highResJpegSizes.contains(highestGenuineJpeg) && !standardJpegSizes.contains(highestGenuineJpeg)
        val highestMegapixels = (highestGenuineJpeg.width.toDouble() * highestGenuineJpeg.height.toDouble()) / 1_000_000.0

        val maxResJpeg = maxResJpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        val maxMegapixels = if (maxResJpeg != null && isUhrSupported) {
            (maxResJpeg.width.toDouble() * maxResJpeg.height.toDouble()) / 1_000_000.0
        } else highestMegapixels

        val recommendedUhr = if (isUhrSupported) maxResJpeg ?: highResJpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } else null

        // Pro Mode capabilities extraction from CameraCharacteristics
        val proCaps = parseProCapabilities(chars)
        val sensorMinFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val sensorPhysSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val availableApertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            ?.filter { it.isFinite() && it > 0f } ?: emptyList()
        val zoomRatioRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val maxDigitalZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        val isManualSensorSupported = availableCapabilities.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        )
        val isManualPostProcessingSupported = availableCapabilities.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING
        )
        val hasIsoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) != null
        val hasExposureTimeRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) != null
        val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val hasAeCompRange = aeCompRange != null && aeCompRange.lower < aeCompRange.upper
        val availableAwbModesCount = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.size ?: 0

        // Dynamic Video Capabilities Detection
        val stabModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf()
        val eisModesList = stabModes.map { mode ->
            when (mode) {
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF -> "OFF"
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON -> "EIS ON"
                2 -> "PREVIEW_STAB"
                else -> "MODE_$mode"
            }
        }
        val isVideoStabSupported = stabModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON) ||
            stabModes.contains(2)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: intArrayOf()
        val oisModesList = oisModes.map { mode ->
            when (mode) {
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF -> "OFF"
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON -> "OIS ON"
                else -> "MODE_$mode"
            }
        }
        val isOisSupported = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        val highSpeedFpsRanges = try {
            standardMap?.highSpeedVideoFpsRanges ?: emptyArray()
        } catch (_: Throwable) {
            emptyArray()
        }
        val is24Supported = fpsRanges.any { it.upper == 24 || it.lower == 24 }
        val is60Supported = fpsRanges.any { it.upper >= 60 }
        val is120Supported = fpsRanges.any { it.upper >= 120 } || highSpeedFpsRanges.any { it.upper >= 120 }
        val encoderSupport = com.example.util.VideoEncoderUtil.detectVideoEncoderSupport()
        val detectedVideoQualities = mutableListOf<VideoQualityOption>()
        val fpsMap = mutableMapOf<VideoQualityOption, List<VideoFpsOption>>()

        // Combine MediaRecorder, SurfaceTexture, and PRIVATE output sizes to avoid partial subset false negatives
        val mrSizes = standardMap?.getOutputSizes(android.media.MediaRecorder::class.java)?.takeIf { it.isNotEmpty() }
        val stSizes = standardMap?.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.takeIf { it.isNotEmpty() }
        val privSizes = standardMap?.getOutputSizes(ImageFormat.PRIVATE)?.takeIf { it.isNotEmpty() }
        val combinedRecorderSizes = ((mrSizes?.toList() ?: emptyList()) +
            (stSizes?.toList() ?: emptyList()) +
            (privSizes?.toList() ?: emptyList())).distinct().toTypedArray()
        val recorderSizes = combinedRecorderSizes.takeIf { it.isNotEmpty() }
        val highSpeedVideoSizes = try {
            standardMap?.highSpeedVideoSizes ?: emptyArray()
        } catch (_: Throwable) {
            emptyArray()
        }

        fun isCameraAndEncoderFpsSupported(width: Int, height: Int, fps: Int): Boolean {
            if (!encoderSupport.canEncodeVideo) return false

            // 1. Camera size match
            val matchingSize = recorderSizes?.firstOrNull { it.width == width && it.height == height }
                ?: recorderSizes?.firstOrNull { it.width >= width && it.height >= height }
                ?: return false

            // 2. Camera target FPS range match
            val cameraSupportsTargetFps = when (fps) {
                0 -> true
                24 -> fpsRanges.any { it.upper == 24 || it.lower == 24 }
                120 -> {
                    val hasAe120 = fpsRanges.any { it.upper >= 120 }
                    val hasHs120 = highSpeedVideoSizes.any { it.width >= width && it.height >= height } &&
                        highSpeedFpsRanges.any { it.upper >= 120 }
                    hasAe120 || hasHs120
                }
                else -> fpsRanges.isEmpty() || fpsRanges.any { it.upper >= fps }
            }
            if (!cameraSupportsTargetFps) {
                return false
            }

            // 3. Camera sensor minimum frame duration check for high-FPS (>30)
            if (fps > 30 && standardMap != null) {
                val minDur = standardMap.getOutputMinFrameDuration(android.media.MediaRecorder::class.java, matchingSize)
                val durNanos = if (minDur > 0) minDur else standardMap.getOutputMinFrameDuration(android.graphics.SurfaceTexture::class.java, matchingSize)
                if (durNanos > 0) {
                    val maxCamFps = 1_000_000_000.0 / durNanos
                    if (maxCamFps < (fps - 1.0)) {
                        return false
                    }
                }
            }

            // 4. Video encoder resolution, rate, bitrate, and configuration verification
            return if (fps == 0) {
                com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(width, height, 30) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(width, height, 24) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(width, height, 15) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(width, height, 0)
            } else {
                com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(width, height, fps)
            }
        }

        val qualitySpecs = listOf(
            Triple(VideoQualityOption.QUALITY_2160P, 3840, 2160),
            Triple(VideoQualityOption.QUALITY_1080P, 1920, 1080),
            Triple(VideoQualityOption.QUALITY_720P, 1280, 720),
            Triple(VideoQualityOption.QUALITY_480P, 640, 480)
        )

        for ((opt, w, h) in qualitySpecs) {
            val is30Ok = isCameraAndEncoderFpsSupported(w, h, 30)
            val isAutoFallbackOk = !is30Ok && isCameraAndEncoderFpsSupported(w, h, 0)
            if (is30Ok || isAutoFallbackOk) {
                detectedVideoQualities.add(opt)
                val fpsList = mutableListOf(VideoFpsOption.FPS_AUTO)
                if (is24Supported && isCameraAndEncoderFpsSupported(w, h, 24)) {
                    fpsList.add(VideoFpsOption.FPS_24)
                }
                if (is30Ok) {
                    fpsList.add(VideoFpsOption.FPS_30)
                }
                if (is60Supported && isCameraAndEncoderFpsSupported(w, h, 60)) {
                    fpsList.add(VideoFpsOption.FPS_60)
                }
                if (is120Supported && isCameraAndEncoderFpsSupported(w, h, 120)) {
                    fpsList.add(VideoFpsOption.FPS_120)
                }
                fpsMap[opt] = fpsList
            }
        }

        // Never fabricate video qualities if hardware/software support is genuinely absent
        val isVideoSupported = encoderSupport.canEncodeVideo && detectedVideoQualities.isNotEmpty()
        val detectedCodecs = if (isVideoSupported) {
            val topOpt = detectedVideoQualities.first()
            val (cw, ch) = when (topOpt) {
                VideoQualityOption.QUALITY_2160P -> 3840 to 2160
                VideoQualityOption.QUALITY_1080P -> 1920 to 1080
                VideoQualityOption.QUALITY_720P -> 1280 to 720
                VideoQualityOption.QUALITY_480P -> 640 to 480
            }
            com.example.util.VideoEncoderUtil.getSupportedVideoCodecs(cw, ch, 30)
        } else {
            emptyList()
        }

        val detectedFps = mutableListOf<VideoFpsOption>()
        if (isVideoSupported) {
            detectedFps.add(VideoFpsOption.FPS_AUTO)
            if (fpsMap.values.any { it.contains(VideoFpsOption.FPS_24) }) {
                detectedFps.add(VideoFpsOption.FPS_24)
            }
            if (fpsMap.values.any { it.contains(VideoFpsOption.FPS_30) }) {
                detectedFps.add(VideoFpsOption.FPS_30)
            }
            if (fpsMap.values.any { it.contains(VideoFpsOption.FPS_60) }) {
                detectedFps.add(VideoFpsOption.FPS_60)
            }
            if (fpsMap.values.any { it.contains(VideoFpsOption.FPS_120) }) {
                detectedFps.add(VideoFpsOption.FPS_120)
            }
        }

        val availableFocalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.filter { it.isFinite() && it > 0f } ?: emptyList()

        val supportedVideoRatios = mutableListOf<com.example.model.CaptureAspectRatio>()
        if (isVideoSupported) {
            val privateSizes = standardMap?.getOutputSizes(ImageFormat.PRIVATE)?.toList() ?: emptyList()
            val surfaceSizes = standardMap?.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.toList() ?: emptyList()
            val videoSizePool = ((recorderSizes?.toList() ?: emptyList()) + privateSizes + surfaceSizes).distinct()

            val supports16_9Video = detectedVideoQualities.any {
                it == VideoQualityOption.QUALITY_2160P ||
                    it == VideoQualityOption.QUALITY_1080P ||
                    it == VideoQualityOption.QUALITY_720P
            } || videoSizePool.any { s ->
                s.width >= 640 && s.height >= 360 &&
                    kotlin.math.abs((s.width.toDouble() / s.height) - (16.0 / 9.0)) < 0.08 &&
                    (com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(s.width, s.height, 30) ||
                        com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(s.width, s.height, 0))
            }
            if (supports16_9Video) {
                supportedVideoRatios.add(com.example.model.CaptureAspectRatio.RATIO_16_9)
            }

            val supports4_3Video = videoSizePool.any { s ->
                s.width >= 640 && s.height >= 480 &&
                    kotlin.math.abs((s.width.toDouble() / s.height) - (4.0 / 3.0)) < 0.08 &&
                    (com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(s.width, s.height, 30) ||
                        com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(s.width, s.height, 0))
            }
            if (supports4_3Video) {
                supportedVideoRatios.add(com.example.model.CaptureAspectRatio.RATIO_4_3)
            }
        }

        val slowMoFpsList = buildList {
            val supports240 = (highSpeedFpsRanges.any { it.upper >= 240 } || fpsRanges.any { it.upper >= 240 }) &&
                (com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(1280, 720, 240) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(640, 480, 240))
            val supports120 = is120Supported &&
                (com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(1280, 720, 120) ||
                    com.example.util.VideoEncoderUtil.isResolutionAndFpsSupported(1920, 1080, 120))
            if (supports240) add(240)
            if (supports120) add(120)
            if (is60Supported || isEmpty()) add(60)
        }

        return CameraSensorCapability(
            cameraId = id,
            facing = facing,
            facingInt = facingInt,
            hardwareLevel = hwLevel,
            pixelArraySize = pixelArray,
            activeArraySize = activeArray,
            isUltraHighResolutionSupported = isUhrSupported && maxResJpegSizes.isNotEmpty(),
            standardJpegSizes = standardJpegSizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            maxResolutionJpegSizes = maxResJpegSizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            highResolutionJpegSizes = highResJpegSizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            standardRawSizes = standardRawSizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            maxResolutionRawSizes = maxResRawSizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            isRawSupported = isRawSupported,
            physicalCameraIds = physicalIds,
            physicalCameras = physicalSubSensors,
            maxJpegMegapixels = maxMegapixels,
            standardMaxJpegMegapixels = highestMegapixels,
            recommendedUhrSize = recommendedUhr,
            hasMaxResolutionMap = hasMaxResMap,
            capabilitiesList = capNames,
            highestGenuineJpegSize = highestGenuineJpeg,
            isHighestGenuineStallStream = isHighestStall,
            allGenuineJpegSizes = allGenuineJpeg,
            proCapabilities = proCaps,
            supportedVideoQualities = detectedVideoQualities.distinct(),
            supportedVideoFps = detectedFps.distinct(),
            supportedFpsPerQuality = fpsMap,
            supportedVideoCodecs = detectedCodecs,
            supportedVideoAspectRatios = supportedVideoRatios.distinct(),
            isVideoRecordingSupported = isVideoSupported,
            isVideoStabilizationSupported = isVideoStabSupported,
            isOisSupported = isOisSupported,
            eisModesList = eisModesList,
            oisModesList = oisModesList,
            targetFpsRanges = fpsRanges.toList(),
            highSpeedVideoFpsRanges = highSpeedFpsRanges.toList(),
            highSpeedVideoSizes = highSpeedVideoSizes.toList(),
            supportedSlowMotionFps = slowMoFpsList,
            availableFocalLengths = availableFocalLengths,
            availableApertures = availableApertures,
            minimumFocusDistance = sensorMinFocusDist,
            sensorPhysicalSizeMm = sensorPhysSize,
            zoomRatioRange = zoomRatioRange,
            maxDigitalZoom = maxDigitalZoom,
            isManualSensorSupported = isManualSensorSupported,
            isManualPostProcessingSupported = isManualPostProcessingSupported,
            hasIsoRange = hasIsoRange,
            hasExposureTimeRange = hasExposureTimeRange,
            hasAeCompensationRange = hasAeCompRange,
            availableAwbModesCount = availableAwbModesCount,
            isDepthOutputSupported = isDepthOutputSupported || physicalSubSensors.any { it.isDepthOutputSupported },
            depth16Sizes = depth16Sizes.sortedByDescending { it.width.toLong() * it.height.toLong() },
            depthPointCloudSizes = depthPointCloudSizes.sortedByDescending { it.width.toLong() * it.height.toLong() }
        )
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    fun detectProCapabilitiesFromCameraInfo(
        cameraInfo: androidx.camera.core.CameraInfo,
        fallbackCapability: CameraSensorCapability? = null
    ): com.example.model.ProCameraCapabilities {
        val c2Info = try {
            androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo)
        } catch (_: Throwable) {
            null
        }
        val camId = try {
            c2Info?.cameraId
        } catch (_: Throwable) {
            null
        } ?: fallbackCapability?.cameraId

        val fallbackChars = if (camId != null) {
            try {
                cameraManager.getCameraCharacteristics(camId)
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        fun <T> charOrFallback(key: CameraCharacteristics.Key<T>): T? {
            val fromInfo = try {
                c2Info?.getCameraCharacteristic(key)
            } catch (_: Throwable) {
                null
            }
            if (fromInfo != null) return fromInfo
            return try {
                fallbackChars?.get(key)
            } catch (_: Throwable) {
                null
            }
        }

        val isoRange = charOrFallback(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = charOrFallback(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocusDist = charOrFallback(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        val aeRange = charOrFallback(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeStepRational = charOrFallback(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val availableAwb = charOrFallback(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)

        val expState = try {
            cameraInfo.exposureState
        } catch (_: Throwable) {
            null
        }
        val effectiveAeRange = aeRange
            ?: expState?.exposureCompensationRange?.takeIf { it.lower < it.upper }
        val effectiveAeStep = if (aeStepRational != null && aeStepRational.denominator != 0) {
            aeStepRational.numerator.toFloat() / aeStepRational.denominator.toFloat()
        } else {
            expState?.exposureCompensationStep?.toFloat()?.takeIf { it > 0f }
                ?: fallbackCapability?.proCapabilities?.evStep
                ?: 0.5f
        }

        val base = fallbackCapability?.proCapabilities
        return buildProCapabilities(
            minIso = isoRange?.lower ?: base?.minIso ?: 100,
            maxIso = isoRange?.upper ?: base?.maxIso ?: 3200,
            minShutter = expRange?.lower ?: base?.minShutterNanos ?: 100_000L,
            maxShutter = expRange?.upper ?: base?.maxShutterNanos ?: 1_000_000_000L,
            maxFocusDist = minFocusDist ?: base?.maxFocusDistance ?: 10f,
            minEv = effectiveAeRange?.lower ?: base?.minEv ?: -4,
            maxEv = effectiveAeRange?.upper ?: base?.maxEv ?: 4,
            evStep = effectiveAeStep,
            availableAwb = availableAwb
        )
    }

    private fun parseProCapabilities(chars: CameraCharacteristics): com.example.model.ProCameraCapabilities {
        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val minIso = isoRange?.lower ?: 100
        val maxIso = isoRange?.upper ?: 3200

        val expTimeRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minShutter = expTimeRange?.lower ?: 100_000L
        val maxShutter = expTimeRange?.upper ?: 1_000_000_000L

        val maxFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f

        val aeRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeStepRational = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        val aeStep = if (aeStepRational != null && aeStepRational.denominator != 0) {
            aeStepRational.numerator.toFloat() / aeStepRational.denominator.toFloat()
        } else 0.5f

        val availableAwb = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)

        return buildProCapabilities(
            minIso = minIso,
            maxIso = maxIso,
            minShutter = minShutter,
            maxShutter = maxShutter,
            maxFocusDist = maxFocusDist,
            minEv = aeRange?.lower ?: -4,
            maxEv = aeRange?.upper ?: 4,
            evStep = aeStep,
            availableAwb = availableAwb
        )
    }

    private fun buildProCapabilities(
        minIso: Int,
        maxIso: Int,
        minShutter: Long,
        maxShutter: Long,
        maxFocusDist: Float,
        minEv: Int,
        maxEv: Int,
        evStep: Float,
        availableAwb: IntArray?
    ): com.example.model.ProCameraCapabilities {
        val safeMinIso = minIso.coerceAtLeast(1)
        val safeMaxIso = maxIso.coerceAtLeast(safeMinIso)
        val isoSteps = com.example.model.ProHardwareRanges.generateIsoStops(safeMinIso, safeMaxIso)

        val safeMinShutter = minShutter.coerceAtLeast(1L)
        val safeMaxShutter = maxShutter.coerceAtLeast(safeMinShutter)
        val shutterSteps = com.example.model.ProHardwareRanges.generateShutterStopsNanos(safeMinShutter, safeMaxShutter)

        val isManualFocusSupported = maxFocusDist > 0f
        val awbModes = availableAwb ?: intArrayOf()
        val supportedAwb = com.example.model.ProWhitebalanceMode.values().filter { mode ->
            mode == com.example.model.ProWhitebalanceMode.AUTO || awbModes.contains(mode.camera2Mode)
        }

        return com.example.model.ProCameraCapabilities(
            isProSupported = true,
            minIso = safeMinIso,
            maxIso = safeMaxIso,
            supportedIsos = isoSteps,
            minShutterNanos = safeMinShutter,
            maxShutterNanos = safeMaxShutter,
            supportedShutterSpeeds = shutterSteps,
            minFocusDistance = 0f,
            maxFocusDistance = maxFocusDist.coerceAtLeast(0f),
            isManualFocusSupported = isManualFocusSupported,
            minEv = minEv,
            maxEv = maxEv.coerceAtLeast(minEv),
            evStep = evStep.takeIf { it.isFinite() && it > 0f } ?: 0.5f,
            supportedAwbModes = if (supportedAwb.isNotEmpty()) supportedAwb else com.example.model.ProWhitebalanceMode.values().toList()
        )
    }

    fun probeMotionSensors(): MotionSensorTelemetry {
        val sensorManager = try {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        } catch (_: Throwable) {
            null
        }
        val rotVec = try { sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) } catch (_: Throwable) { null }
        val gameRotVec = try { sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) } catch (_: Throwable) { null }
        val gyro = try { sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } catch (_: Throwable) { null }
        val accel = try { sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } catch (_: Throwable) { null }

        val entries = listOf(
            MotionSensorEntry(
                sensorTypeName = "TYPE_ROTATION_VECTOR",
                isAvailable = rotVec != null,
                hardwareName = rotVec?.name,
                vendor = rotVec?.vendor,
                maxRange = rotVec?.maximumRange
            ),
            MotionSensorEntry(
                sensorTypeName = "TYPE_GAME_ROTATION_VECTOR",
                isAvailable = gameRotVec != null,
                hardwareName = gameRotVec?.name,
                vendor = gameRotVec?.vendor,
                maxRange = gameRotVec?.maximumRange
            ),
            MotionSensorEntry(
                sensorTypeName = "TYPE_GYROSCOPE",
                isAvailable = gyro != null,
                hardwareName = gyro?.name,
                vendor = gyro?.vendor,
                maxRange = gyro?.maximumRange
            ),
            MotionSensorEntry(
                sensorTypeName = "TYPE_ACCELEROMETER",
                isAvailable = accel != null,
                hardwareName = accel?.name,
                vendor = accel?.vendor,
                maxRange = accel?.maximumRange
            )
        )

        val (source, status) = when {
            rotVec != null -> "Quaternion Rotation Vector (${rotVec.name})" to DiagnosticPillStatus.NATIVE_HARDWARE
            gameRotVec != null -> "Game Rotation Vector Quaternion Fallback (${gameRotVec.name})" to DiagnosticPillStatus.FALLBACK_ACTIVE
            gyro != null -> "Gyroscope Quaternion Integration Fallback (${gyro.name})" to DiagnosticPillStatus.FALLBACK_ACTIVE
            accel != null -> "Accelerometer Gravity Vector Only (Limited Sweep Tracking)" to DiagnosticPillStatus.FALLBACK_ACTIVE
            else -> "No Hardware Motion Sensors Detected" to DiagnosticPillStatus.UNSUPPORTED
        }

        return MotionSensorTelemetry(
            activeTrackingSource = source,
            status = status,
            sensors = entries
        )
    }

    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    private fun selectorForCamera(cameraId: String, facingInt: Int): CameraSelector {
        return CameraSelector.Builder()
            .addCameraFilter { infos ->
                val exact = infos.filter { info ->
                    try {
                        Camera2CameraInfo.from(info).cameraId == cameraId
                    } catch (_: Throwable) {
                        false
                    }
                }
                exact.ifEmpty { infos }
            }
            .let { builder ->
                when (facingInt) {
                    CameraCharacteristics.LENS_FACING_BACK -> builder.requireLensFacing(CameraSelector.LENS_FACING_BACK)
                    CameraCharacteristics.LENS_FACING_FRONT -> builder.requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                    else -> builder
                }
            }
            .build()
    }

    suspend fun probeDiagnosticsDashboard(
        oemMode: com.example.model.OemEnhancementMode = com.example.model.OemEnhancementMode.AUTOMATIC,
        activeCameraId: String? = null,
        activeFacing: Int = CameraSelector.LENS_FACING_BACK,
        capturePriority: CapturePriority = CapturePriority.LATENCY,
        isHdrSettingEnabled: Boolean = false
    ): DiagnosticsDashboardData = withContext(Dispatchers.Default) {
        val cameras = detectAllCameras(forceRefresh = true)
        val oemRegistry = com.example.oem.OemAdapterRegistry()
        val activeOemAdapter = oemRegistry.resolveActiveAdapter(context, oemMode)
        val motionTelemetry = probeMotionSensors()
        val openCvReady = try {
            OpenCvRuntime.ensureInitialized()
        } catch (_: Throwable) {
            false
        }

        val mainExecutor = try {
            ContextCompat.getMainExecutor(context)
        } catch (_: Throwable) {
            java.util.concurrent.Executor { it.run() }
        }

        val cameraProvider: ProcessCameraProvider? = withTimeoutOrNull(1800L) {
            try {
                val future = ProcessCameraProvider.getInstance(context.applicationContext)
                suspendCancellableCoroutine { cont ->
                    future.addListener(
                        {
                            try {
                                if (cont.isActive) cont.resume(future.get())
                            } catch (_: Throwable) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                        mainExecutor
                    )
                }
            } catch (_: Throwable) {
                null
            }
        }

        val extensionsManager: ExtensionsManager? = if (cameraProvider != null) {
            withTimeoutOrNull(1800L) {
                try {
                    val extFuture = ExtensionsManager.getInstanceAsync(context.applicationContext, cameraProvider)
                    suspendCancellableCoroutine { cont ->
                        extFuture.addListener(
                            {
                                try {
                                    if (cont.isActive) cont.resume(extFuture.get())
                                } catch (_: Throwable) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            },
                            mainExecutor
                        )
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        } else {
            null
        }

        val lensExtensionMap = mutableMapOf<String, LensExtensionSupport>()
        for (cam in cameras) {
            val selector = selectorForCamera(cam.cameraId, cam.facingInt)
            val isHdrAvail = try {
                extensionsManager?.isExtensionAvailable(selector, ExtensionMode.HDR)
            } catch (_: Throwable) {
                null
            }
            val isBokehAvail = try {
                extensionsManager?.isExtensionAvailable(selector, ExtensionMode.BOKEH)
            } catch (_: Throwable) {
                null
            }
            val isNightAvail = try {
                extensionsManager?.isExtensionAvailable(selector, ExtensionMode.NIGHT)
            } catch (_: Throwable) {
                null
            }
            val isZslSupported = try {
                cameraProvider?.getCameraInfo(selector)?.isZslSupported
            } catch (_: Throwable) {
                null
            }
            lensExtensionMap[cam.cameraId] = LensExtensionSupport(
                cameraId = cam.cameraId,
                isHdrExtensionAvailable = isHdrAvail,
                isBokehExtensionAvailable = isBokehAvail,
                isNightExtensionAvailable = isNightAvail,
                isZslSupported = isZslSupported
            )
        }

        val activeCam = cameras.firstOrNull { it.cameraId == activeCameraId }
            ?: cameras.firstOrNull { it.facingInt == activeFacing }
            ?: cameras.firstOrNull()
        val activeExt = activeCam?.let { lensExtensionMap[it.cameraId] }

        val coreEngines = listOf(
            DiagnosticEngineBadge(
                name = "OpenCV Stitcher",
                status = if (openCvReady) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.UNSUPPORTED,
                pillLabel = if (openCvReady) "SUPPORTED" else "UNSUPPORTED",
                detail = if (openCvReady) {
                    "OpenCV Stitcher.PANORAMA native library initialized"
                } else {
                    OpenCvRuntime.lastInitError ?: "OpenCV native initialization failed"
                }
            ),
            DiagnosticEngineBadge(
                name = "CameraX Provider",
                status = if (cameraProvider != null) DiagnosticPillStatus.NATIVE_HARDWARE else DiagnosticPillStatus.FALLBACK_ACTIVE,
                pillLabel = if (cameraProvider != null) "NATIVE HARDWARE" else "FALLBACK ACTIVE",
                detail = if (cameraProvider != null) {
                    "ProcessCameraProvider bound (${cameras.size} Camera2 HAL nodes)"
                } else {
                    "CameraManager HAL inspection active (Provider unavailable in current context)"
                }
            ),
            DiagnosticEngineBadge(
                name = "ExtensionsManager",
                status = when {
                    extensionsManager != null -> DiagnosticPillStatus.SUPPORTED
                    cameraProvider != null -> DiagnosticPillStatus.FALLBACK_ACTIVE
                    else -> DiagnosticPillStatus.UNSUPPORTED
                },
                pillLabel = when {
                    extensionsManager != null -> "SUPPORTED"
                    cameraProvider != null -> "FALLBACK ACTIVE"
                    else -> "UNSUPPORTED"
                },
                detail = if (extensionsManager != null) {
                    "CameraX Vendor Extensions probed per lens"
                } else {
                    "Vendor ExtensionsManager unavailable; using Camera2 + GL/Software pipelines"
                }
            )
        )

        val totalPhysicalCount = cameras.flatMap { it.physicalCameraIds }.distinct().size
        val deviceOverview = DeviceOverviewTelemetry(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" },
            model = Build.MODEL.orEmpty().ifBlank { "Unknown" },
            device = Build.DEVICE.orEmpty().ifBlank { "Unknown" },
            hardware = Build.HARDWARE.orEmpty().ifBlank { "Unknown" },
            androidRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" },
            sdkInt = Build.VERSION.SDK_INT,
            totalLogicalCameras = cameras.size,
            totalPhysicalCameras = totalPhysicalCount,
            cameraIds = cameras.map { it.cameraId },
            activeOemEngineName = activeOemAdapter.adapterName,
            oemModeName = oemMode.displayName,
            coreEngines = coreEngines
        )

        val featureMatrix = buildFeatureHealthMatrix(
            activeCam = activeCam,
            activeExt = activeExt,
            capturePriority = capturePriority,
            isHdrSettingEnabled = isHdrSettingEnabled,
            motionTelemetry = motionTelemetry,
            openCvReady = openCvReady
        )

        val captureMap = cameras.mapNotNull { cam ->
            getCaptureTestResult(cam.cameraId)?.let { cam.cameraId to it }
        }.toMap()
        val records = resolutionCaptureRecords.toList()
        val report = buildDiagnosticReportText(
            cameras = cameras,
            deviceOverview = deviceOverview,
            featureMatrix = featureMatrix,
            lensExtensionMap = lensExtensionMap,
            motionTelemetry = motionTelemetry,
            oemMode = oemMode
        )

        DiagnosticsDashboardData(
            generatedTimestampMs = System.currentTimeMillis(),
            activeCameraId = activeCam?.cameraId,
            deviceOverview = deviceOverview,
            featureHealthMatrix = featureMatrix,
            cameras = cameras,
            lensExtensionMap = lensExtensionMap,
            motionSensors = motionTelemetry,
            captureVerificationMap = captureMap,
            shutterRecords = records,
            plainTextReport = report
        )
    }

    fun buildImmediateDashboardSnapshot(
        oemMode: com.example.model.OemEnhancementMode = com.example.model.OemEnhancementMode.AUTOMATIC,
        activeCameraId: String? = null,
        activeFacing: Int = CameraSelector.LENS_FACING_BACK,
        capturePriority: CapturePriority = CapturePriority.LATENCY,
        isHdrSettingEnabled: Boolean = false
    ): DiagnosticsDashboardData {
        val cameras = detectAllCameras(forceRefresh = true)
        val oemRegistry = com.example.oem.OemAdapterRegistry()
        val activeOemAdapter = oemRegistry.resolveActiveAdapter(context, oemMode)
        val motionTelemetry = probeMotionSensors()
        val openCvReady = try { OpenCvRuntime.ensureInitialized() } catch (_: Throwable) { false }
        val activeCam = cameras.firstOrNull { it.cameraId == activeCameraId }
            ?: cameras.firstOrNull { it.facingInt == activeFacing }
            ?: cameras.firstOrNull()
        val coreEngines = listOf(
            DiagnosticEngineBadge(
                name = "OpenCV Stitcher",
                status = if (openCvReady) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.UNSUPPORTED,
                pillLabel = if (openCvReady) "SUPPORTED" else "UNSUPPORTED",
                detail = if (openCvReady) {
                    "OpenCV Stitcher.PANORAMA native library initialized"
                } else {
                    OpenCvRuntime.lastInitError ?: "OpenCV native initialization failed"
                }
            ),
            DiagnosticEngineBadge(
                name = "CameraX Provider",
                status = DiagnosticPillStatus.FALLBACK_ACTIVE,
                pillLabel = "PROBING...",
                detail = "Querying ProcessCameraProvider & Camera2 HAL nodes"
            ),
            DiagnosticEngineBadge(
                name = "ExtensionsManager",
                status = DiagnosticPillStatus.FALLBACK_ACTIVE,
                pillLabel = "PROBING...",
                detail = "Querying Vendor Extensions per lens"
            )
        )
        val totalPhysicalCount = cameras.flatMap { it.physicalCameraIds }.distinct().size
        val deviceOverview = DeviceOverviewTelemetry(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" },
            model = Build.MODEL.orEmpty().ifBlank { "Unknown" },
            device = Build.DEVICE.orEmpty().ifBlank { "Unknown" },
            hardware = Build.HARDWARE.orEmpty().ifBlank { "Unknown" },
            androidRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" },
            sdkInt = Build.VERSION.SDK_INT,
            totalLogicalCameras = cameras.size,
            totalPhysicalCameras = totalPhysicalCount,
            cameraIds = cameras.map { it.cameraId },
            activeOemEngineName = activeOemAdapter.adapterName,
            oemModeName = oemMode.displayName,
            coreEngines = coreEngines
        )
        val featureMatrix = buildFeatureHealthMatrix(
            activeCam = activeCam,
            activeExt = null,
            capturePriority = capturePriority,
            isHdrSettingEnabled = isHdrSettingEnabled,
            motionTelemetry = motionTelemetry,
            openCvReady = openCvReady
        )
        val captureMap = cameras.mapNotNull { cam ->
            getCaptureTestResult(cam.cameraId)?.let { cam.cameraId to it }
        }.toMap()
        val records = resolutionCaptureRecords.toList()
        val report = buildDiagnosticReportText(
            cameras = cameras,
            deviceOverview = deviceOverview,
            featureMatrix = featureMatrix,
            lensExtensionMap = emptyMap(),
            motionTelemetry = motionTelemetry,
            oemMode = oemMode
        )
        return DiagnosticsDashboardData(
            generatedTimestampMs = System.currentTimeMillis(),
            activeCameraId = activeCam?.cameraId,
            deviceOverview = deviceOverview,
            featureHealthMatrix = featureMatrix,
            cameras = cameras,
            lensExtensionMap = emptyMap(),
            motionSensors = motionTelemetry,
            captureVerificationMap = captureMap,
            shutterRecords = records,
            plainTextReport = report
        )
    }

    private fun buildFeatureHealthMatrix(
        activeCam: CameraSensorCapability?,
        activeExt: LensExtensionSupport?,
        capturePriority: CapturePriority,
        isHdrSettingEnabled: Boolean,
        motionTelemetry: MotionSensorTelemetry,
        openCvReady: Boolean
    ): List<FeatureHealthRow> {
        val camLabel = activeCam?.let { "Cam ${it.cameraId}" } ?: "Active Lens"

        // 1. Standard & Hi-Res Capture
        val zslFlag = activeExt?.isZslSupported
        val activeCapturePipeline = if (capturePriority == CapturePriority.LATENCY) {
            "MINIMIZE_LATENCY"
        } else {
            "MAXIMIZE_QUALITY"
        }
        val zslNote = when (zslFlag) {
            true -> "ZSL HAL supported (intentionally bypassed to preserve full >8MP streams)"
            false -> "ZSL HAL not exposed"
            null -> "ZSL flag unprobed"
        }
        val maxResMapNote = if (activeCam?.hasMaxResolutionMap == true) {
            "SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION exposed (${activeCam.maxResolutionJpegSizes.size} sizes)"
        } else {
            "MAXIMUM_RESOLUTION HAL map not exposed; using ${if ((activeCam?.highResolutionJpegSizes?.size ?: 0) > 0) "High-Res Stall" else "Standard"} stream"
        }
        val standardRow = FeatureHealthRow(
            id = "standard_hires",
            title = "Standard & Hi-Res Capture",
            status = when {
                activeCam == null -> DiagnosticPillStatus.UNSUPPORTED
                activeCam.hasMaxResolutionMap || activeCam.hardwareLevel in listOf("FULL", "LEVEL_3") -> DiagnosticPillStatus.NATIVE_HARDWARE
                else -> DiagnosticPillStatus.SUPPORTED
            },
            pillLabel = when {
                activeCam == null -> "UNSUPPORTED"
                activeCam.hasMaxResolutionMap || activeCam.hardwareLevel in listOf("FULL", "LEVEL_3") -> "NATIVE HARDWARE"
                else -> "SUPPORTED"
            },
            explanation = "$activeCapturePipeline active ($camLabel) • $zslNote • $maxResMapNote."
        )

        // 2. HDR Mode
        val hdrAvail = activeExt?.isHdrExtensionAvailable == true
        val hdrRow = FeatureHealthRow(
            id = "hdr_mode",
            title = "HDR Mode",
            status = if (hdrAvail) DiagnosticPillStatus.NATIVE_HARDWARE else DiagnosticPillStatus.FALLBACK_ACTIVE,
            pillLabel = if (hdrAvail) "NATIVE HARDWARE" else "FALLBACK ACTIVE",
            explanation = if (hdrAvail) {
                "Native OEM HDR Extension (ExtensionMode.HDR) active on $camLabel${if (!isHdrSettingEnabled) " (toggle currently OFF)" else ""}."
            } else {
                "ExtensionMode.HDR unavailable on $camLabel; Software HDR Tone-Mapping (HdrToneMapper) fallback active."
            }
        )

        // 3. Portrait Mode
        val bokehAvail = activeExt?.isBokehExtensionAvailable == true
        val depthAvail = activeCam?.isDepthOutputSupported == true
        val portraitRow = FeatureHealthRow(
            id = "portrait_mode",
            title = "Portrait Mode",
            status = if (bokehAvail || depthAvail) DiagnosticPillStatus.NATIVE_HARDWARE else DiagnosticPillStatus.FALLBACK_ACTIVE,
            pillLabel = if (bokehAvail || depthAvail) "NATIVE HARDWARE" else "FALLBACK ACTIVE",
            explanation = when {
                bokehAvail -> "Hardware / OEM Bokeh Extension (ExtensionMode.BOKEH) supported on $camLabel${if (depthAvail) " with DEPTH_OUTPUT" else ""}."
                depthAvail -> "Hardware DEPTH_OUTPUT / DEPTH16 sensor map active on $camLabel (OEM Bokeh unavailable)."
                else -> "ExtensionMode.BOKEH & DEPTH_OUTPUT absent on $camLabel; Software Portrait Depth Fallback (AI + GL Bokeh) active."
            }
        )

        // 4. Night Mode
        val nightAvail = activeExt?.isNightExtensionAvailable == true
        val nightRow = FeatureHealthRow(
            id = "night_mode",
            title = "Night Mode",
            status = if (nightAvail) DiagnosticPillStatus.NATIVE_HARDWARE else DiagnosticPillStatus.FALLBACK_ACTIVE,
            pillLabel = if (nightAvail) "NATIVE HARDWARE" else "FALLBACK ACTIVE",
            explanation = if (nightAvail) {
                "Native OEM Night Extension (ExtensionMode.NIGHT) active on $camLabel."
            } else {
                "ExtensionMode.NIGHT unavailable on $camLabel; Multi-Frame Software Stacking Fallback active."
            }
        )

        // 5. RAW / DNG Capture
        val allRawSizes = ((activeCam?.standardRawSizes ?: emptyList()) + (activeCam?.maxResolutionRawSizes ?: emptyList()))
            .distinctBy { it.width to it.height }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
        val rawSupported = activeCam?.isRawSupported == true && allRawSizes.isNotEmpty()
        val rawSizesStr = allRawSizes.take(2).joinToString(", ") { "${it.width}×${it.height}" }
        val rawRow = FeatureHealthRow(
            id = "raw_dng",
            title = "RAW / DNG Capture",
            status = if (rawSupported) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.UNSUPPORTED,
            pillLabel = if (rawSupported) "SUPPORTED" else "UNSUPPORTED",
            explanation = if (rawSupported) {
                "REQUEST_AVAILABLE_CAPABILITIES_RAW supported on $camLabel ($rawSizesStr${if (allRawSizes.size > 2) " +${allRawSizes.size - 2}" else ""})."
            } else {
                "Unsupported on this sensor (RAW disabled — REQUEST_AVAILABLE_CAPABILITIES_RAW not exposed on $camLabel)."
            }
        )

        // 6. Pro Manual Controls
        val isoOk = activeCam != null && (activeCam.isManualSensorSupported || activeCam.hasIsoRange) && activeCam.hasIsoRange
        val shutterOk = activeCam != null && (activeCam.isManualSensorSupported || activeCam.hasExposureTimeRange) && activeCam.hasExposureTimeRange
        val focusOk = activeCam != null && activeCam.minimumFocusDistance > 0f && activeCam.proCapabilities.isManualFocusSupported
        val wbOk = activeCam != null && (activeCam.isManualPostProcessingSupported || activeCam.availableAwbModesCount > 1)
        val proFlags = listOf(
            ProControlHealthFlag(
                label = "ISO",
                isSupported = isoOk,
                detail = if (isoOk) "${activeCam!!.proCapabilities.minIso}–${activeCam.proCapabilities.maxIso}" else "Locked by HAL"
            ),
            ProControlHealthFlag(
                label = "Shutter",
                isSupported = shutterOk,
                detail = if (shutterOk) "Manual Exposure Range" else "Locked by HAL"
            ),
            ProControlHealthFlag(
                label = "Manual Focus",
                isSupported = focusOk,
                detail = if (focusOk) String.format(Locale.US, "%.1fD max", activeCam!!.minimumFocusDistance) else "Fixed Focus"
            ),
            ProControlHealthFlag(
                label = "White Balance",
                isSupported = wbOk,
                detail = if (wbOk) "${activeCam!!.availableAwbModesCount} AWB modes" else "Auto WB Only"
            )
        )
        val proSupportedCount = proFlags.count { it.isSupported }
        val proStatus = when {
            activeCam == null -> DiagnosticPillStatus.UNSUPPORTED
            activeCam.isManualSensorSupported && activeCam.isManualPostProcessingSupported && proSupportedCount == 4 ->
                DiagnosticPillStatus.NATIVE_HARDWARE
            proSupportedCount > 0 -> DiagnosticPillStatus.FALLBACK_ACTIVE
            else -> DiagnosticPillStatus.UNSUPPORTED
        }
        val lockedList = proFlags.filter { !it.isSupported }.joinToString(", ") { it.label }
        val proRow = FeatureHealthRow(
            id = "pro_manual",
            title = "Pro Manual Controls",
            status = proStatus,
            pillLabel = when (proStatus) {
                DiagnosticPillStatus.NATIVE_HARDWARE -> "NATIVE HARDWARE"
                DiagnosticPillStatus.FALLBACK_ACTIVE -> "FALLBACK ACTIVE"
                else -> "UNSUPPORTED"
            },
            explanation = when {
                activeCam == null -> "No active lens characteristics available."
                proSupportedCount == 4 && activeCam.isManualSensorSupported ->
                    "MANUAL_SENSOR & MANUAL_POST_PROCESSING active; all 4 manual controls unlocked on $camLabel."
                proSupportedCount > 0 ->
                    "Partial Camera2 manual control on $camLabel (Locked/Unsupported: ${lockedList.ifBlank { "POST_PROCESSING" }})."
                else ->
                    "MANUAL_SENSOR & MANUAL_POST_PROCESSING unsupported on $camLabel; Auto exposure/focus active."
            },
            subFlags = proFlags
        )

        // 7. Panorama & Motion Sensors
        val panoStatus = when {
            !openCvReady -> DiagnosticPillStatus.UNSUPPORTED
            motionTelemetry.status == DiagnosticPillStatus.NATIVE_HARDWARE -> DiagnosticPillStatus.NATIVE_HARDWARE
            motionTelemetry.status == DiagnosticPillStatus.FALLBACK_ACTIVE -> DiagnosticPillStatus.FALLBACK_ACTIVE
            else -> DiagnosticPillStatus.UNSUPPORTED
        }
        val panoRow = FeatureHealthRow(
            id = "panorama_sensors",
            title = "Panorama & Motion Sensors",
            status = panoStatus,
            pillLabel = when (panoStatus) {
                DiagnosticPillStatus.NATIVE_HARDWARE -> "NATIVE HARDWARE"
                DiagnosticPillStatus.FALLBACK_ACTIVE -> "FALLBACK ACTIVE"
                else -> "UNSUPPORTED"
            },
            explanation = if (openCvReady) {
                "${motionTelemetry.activeTrackingSource} + OpenCV Stitcher."
            } else {
                "OpenCV Stitcher unavailable (${OpenCvRuntime.lastInitError ?: "init failed"}); Sensor: ${motionTelemetry.activeTrackingSource}."
            }
        )

        return listOf(standardRow, hdrRow, portraitRow, nightRow, rawRow, proRow, panoRow)
    }

    fun generateDiagnosticReport(oemMode: com.example.model.OemEnhancementMode = com.example.model.OemEnhancementMode.AUTOMATIC): String {
        val cameras = detectAllCameras()
        val oemRegistry = com.example.oem.OemAdapterRegistry()
        val activeOemAdapter = oemRegistry.resolveActiveAdapter(context, oemMode)
        val motionTelemetry = probeMotionSensors()
        val openCvReady = try { OpenCvRuntime.ensureInitialized() } catch (_: Throwable) { false }
        val totalPhysicalCount = cameras.flatMap { it.physicalCameraIds }.distinct().size
        val overview = DeviceOverviewTelemetry(
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" },
            model = Build.MODEL.orEmpty().ifBlank { "Unknown" },
            device = Build.DEVICE.orEmpty().ifBlank { "Unknown" },
            hardware = Build.HARDWARE.orEmpty().ifBlank { "Unknown" },
            androidRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" },
            sdkInt = Build.VERSION.SDK_INT,
            totalLogicalCameras = cameras.size,
            totalPhysicalCameras = totalPhysicalCount,
            cameraIds = cameras.map { it.cameraId },
            activeOemEngineName = activeOemAdapter.adapterName,
            oemModeName = oemMode.displayName,
            coreEngines = listOf(
                DiagnosticEngineBadge(
                    name = "OpenCV Stitcher",
                    status = if (openCvReady) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.UNSUPPORTED,
                    pillLabel = if (openCvReady) "SUPPORTED" else "UNSUPPORTED",
                    detail = if (openCvReady) "OpenCV Stitcher initialized" else "Unavailable"
                )
            )
        )
        val matrix = buildFeatureHealthMatrix(
            activeCam = cameras.firstOrNull(),
            activeExt = null,
            capturePriority = CapturePriority.LATENCY,
            isHdrSettingEnabled = false,
            motionTelemetry = motionTelemetry,
            openCvReady = openCvReady
        )
        return buildDiagnosticReportText(
            cameras = cameras,
            deviceOverview = overview,
            featureMatrix = matrix,
            lensExtensionMap = emptyMap(),
            motionTelemetry = motionTelemetry,
            oemMode = oemMode
        )
    }

    private fun buildDiagnosticReportText(
        cameras: List<CameraSensorCapability>,
        deviceOverview: DeviceOverviewTelemetry,
        featureMatrix: List<FeatureHealthRow>,
        lensExtensionMap: Map<String, LensExtensionSupport>,
        motionTelemetry: MotionSensorTelemetry,
        oemMode: com.example.model.OemEnhancementMode
    ): String {
        val oemRegistry = com.example.oem.OemAdapterRegistry()
        val sb = StringBuilder()
        sb.appendLine("==================================================")
        sb.appendLine("STU•D•O CAMERA CAPABILITY DIAGNOSTIC REPORT")
        sb.appendLine("Device: ${deviceOverview.manufacturer} ${deviceOverview.model} (${deviceOverview.device} / HW: ${deviceOverview.hardware})")
        sb.appendLine("Android OS: ${deviceOverview.androidRelease} (API ${deviceOverview.sdkInt})")
        sb.appendLine("Total Accessible Cameras: ${deviceOverview.totalLogicalCameras} Logical (${deviceOverview.totalPhysicalCameras} Physical IDs)")
        sb.appendLine("Active OEM Engine: ${deviceOverview.activeOemEngineName} [Mode: ${deviceOverview.oemModeName}]")
        sb.appendLine("Core Engines: ${deviceOverview.coreEngines.joinToString(" | ") { "${it.name}: ${it.pillLabel}" }}")
        sb.appendLine("Diagnostic Protocol: Direct Camera2 HAL3 Inspection")
        sb.appendLine("Note: All metrics read from standard public Android Camera2, SensorManager & CameraX APIs.")
        sb.appendLine("==================================================")
        sb.appendLine()

        sb.appendLine("FEATURE HEALTH & ACTIVE FALLBACK MATRIX")
        sb.appendLine("--------------------------------------------------")
        featureMatrix.forEach { row ->
            sb.appendLine("• ${row.title} [${row.pillLabel}]: ${row.explanation}")
            if (row.subFlags.isNotEmpty()) {
                sb.appendLine("  Controls: ${row.subFlags.joinToString(", ") { "${it.label}=${if (it.isSupported) "OK (${it.detail})" else "LOCKED (${it.detail})"}" }}")
            }
        }
        sb.appendLine()

        sb.appendLine("MOTION & QUATERNION SENSORS")
        sb.appendLine("--------------------------------------------------")
        sb.appendLine("Active Sweep Source: ${motionTelemetry.activeTrackingSource}")
        motionTelemetry.sensors.forEach { s ->
            sb.appendLine("  • ${s.sensorTypeName}: ${if (s.isAvailable) "${s.hardwareName} (${s.vendor})" else "Not present"}")
        }
        sb.appendLine()

        for (cam in cameras) {
            sb.appendLine("--------------------------------------------------")
            sb.appendLine("CAMERA ID: ${cam.cameraId} [${cam.facing}]")
            sb.appendLine("Hardware Support Level: ${cam.hardwareLevel}")
            if (cam.availableFocalLengths.isNotEmpty()) {
                val focalStr = cam.availableFocalLengths.joinToString(", ") {
                    com.example.util.CameraMetadataUtil.formatFocalLengthMm(it) ?: "${it}mm"
                }
                sb.appendLine("Available Focal Lengths (LENS_INFO_AVAILABLE_FOCAL_LENGTHS): [$focalStr]")
            }
            if (cam.availableApertures.isNotEmpty()) {
                val apStr = cam.availableApertures.joinToString(", ") { String.format(Locale.US, "f/%.2f", it) }
                sb.appendLine("Available Apertures (LENS_INFO_AVAILABLE_APERTURES): [$apStr]")
            }
            cam.sensorPhysicalSizeMm?.let { phys ->
                sb.appendLine("Sensor Physical Size: ${String.format(Locale.US, "%.2f × %.2f mm", phys.width, phys.height)}")
            }
            val zoomText = cam.zoomRatioRange?.let {
                String.format(Locale.US, "%.2fx – %.1fx (CONTROL_ZOOM_RATIO_RANGE)", it.lower, it.upper)
            } ?: String.format(Locale.US, "1.0x – %.1fx (Digital Max)", cam.maxDigitalZoom)
            sb.appendLine("Zoom Ratio Range: $zoomText")
            sb.appendLine("Pro Sensor Bounds: ISO ${cam.proCapabilities.minIso}–${cam.proCapabilities.maxIso} | Shutter ${cam.proCapabilities.minShutterNanos}ns–${cam.proCapabilities.maxShutterNanos}ns | MinFocus ${String.format(Locale.US, "%.2fD", cam.minimumFocusDistance)} | EV [${cam.proCapabilities.minEv}..${cam.proCapabilities.maxEv}] step ${cam.proCapabilities.evStep}")
            sb.appendLine("Stabilization: OIS=${if (cam.isOisSupported) "ON" else "OFF"} (${cam.oisModesList.joinToString()}) | EIS=${if (cam.isVideoStabilizationSupported) "ON" else "OFF"} (${cam.eisModesList.joinToString()})")
            if (cam.highSpeedVideoSizes.isNotEmpty() || cam.highSpeedVideoFpsRanges.isNotEmpty()) {
                val hsFps = cam.highSpeedVideoFpsRanges.joinToString { "${it.lower}-${it.upper}fps" }
                sb.appendLine("Constrained High-Speed Video: Sizes=${cam.highSpeedVideoSizes.size}, FPS=[$hsFps]")
            }

            lensExtensionMap[cam.cameraId]?.let { ext ->
                sb.appendLine("CameraX Probe: ZSL=${ext.isZslSupported ?: "N/A"}, HDR_EXT=${ext.isHdrExtensionAvailable ?: "N/A"}, BOKEH_EXT=${ext.isBokehExtensionAvailable ?: "N/A"}, NIGHT_EXT=${ext.isNightExtensionAvailable ?: "N/A"}")
            }

            // Pixel Array vs Active Array
            val pixelStr = if (cam.pixelArraySize != null) {
                val mp = (cam.pixelArraySize.width.toDouble() * cam.pixelArraySize.height.toDouble()) / 1_000_000.0
                "${cam.pixelArraySize.width} × ${cam.pixelArraySize.height} (${String.format(Locale.US, "%.2f", mp)} MP)"
            } else "Unknown"
            sb.appendLine("Sensor Pixel Array: $pixelStr")

            val activeStr = if (cam.activeArraySize != null) {
                val w = cam.activeArraySize.width()
                val h = cam.activeArraySize.height()
                val mp = (w.toDouble() * h.toDouble()) / 1_000_000.0
                "Rect(${cam.activeArraySize.left}, ${cam.activeArraySize.top}, ${cam.activeArraySize.right}, ${cam.activeArraySize.bottom}) -> $w × $h (${String.format(Locale.US, "%.2f", mp)} MP)"
            } else "Not Reported by HAL"
            sb.appendLine("Sensor Active Array: $activeStr")

            // Available Capabilities
            if (cam.capabilitiesList.isNotEmpty()) {
                sb.appendLine("Advertised Capabilities: [${cam.capabilitiesList.joinToString(", ")}]")
            }

            // UHR Capability & Max Resolution Map
            sb.appendLine("Ultra-High-Res Capability (REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR): ${if (cam.isUltraHighResolutionSupported) "YES (Advertised)" else "NO (Not Advertised by HAL)"}")
            sb.appendLine("Max-Resolution Stream Map (SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION): ${if (cam.hasMaxResolutionMap) "PRESENT" else "NULL (Not Exposed by HAL)"}")

            if (cam.recommendedUhrSize != null) {
                val uhrMp = (cam.recommendedUhrSize.width.toDouble() * cam.recommendedUhrSize.height.toDouble()) / 1_000_000.0
                sb.appendLine("Configured Maximum Resolution: ${cam.recommendedUhrSize.width} × ${cam.recommendedUhrSize.height} (${String.format(Locale.US, "%.2f", uhrMp)} MP)")
            }

            // RAW Support
            sb.appendLine("RAW_SENSOR Support: ${if (cam.isRawSupported) "YES (Supported)" else "NO"}")
            val depthSummary = when {
                cam.depth16Sizes.isNotEmpty() -> "YES (DEPTH16 ${cam.depth16Sizes.first().width}×${cam.depth16Sizes.first().height})"
                cam.isDepthOutputSupported -> "YES (DEPTH_OUTPUT capability / sub-sensor)"
                else -> "NO (AI + Multi-Cue Software Portrait Depth Fallback)"
            }
            sb.appendLine("Portrait Hardware Depth: $depthSummary")

            // Logical / Physical Camera Sub-Sensors
            if (cam.physicalCameraIds.isNotEmpty()) {
                sb.appendLine("Logical Multi-Camera Physical IDs: [${cam.physicalCameraIds.joinToString(", ")}]")
                for (sub in cam.physicalCameras) {
                    sb.appendLine("  -> Physical Sub-Camera [ID ${sub.physicalId}]:")
                    val pPixel = sub.pixelArraySize?.let { "${it.width} × ${it.height}" } ?: "Unknown"
                    val pActive = sub.activeArraySize?.let { "${it.width()} × ${it.height()}" } ?: "Unknown"
                    sb.appendLine("     Pixel Array: $pPixel | Active Array: $pActive")
                    val topStd = sub.standardJpegSizes.firstOrNull()?.let { "${it.width} × ${it.height}" } ?: "None"
                    sb.appendLine("     Standard JPEG Top Size: $topStd (Total sizes: ${sub.standardJpegSizes.size})")
                    if (sub.maxResolutionJpegSizes.isNotEmpty()) {
                        sb.appendLine("     Max-Res Stream Top Size: ${sub.maxResolutionJpegSizes.first().width} × ${sub.maxResolutionJpegSizes.first().height}")
                    }
                    if (sub.standardRawSizes.isNotEmpty()) {
                        sb.appendLine("     Standard RAW Top Size: ${sub.standardRawSizes.first().width} × ${sub.standardRawSizes.first().height}")
                    }
                }
            } else {
                sb.appendLine("Logical Multi-Camera Physical IDs: None (Independent Physical Camera Node)")
            }

            // Capture Verification Test Status
            sb.appendLine("Hardware Capture Verification Status:")
            val testResult = getCaptureTestResult(cam.cameraId)
            if (testResult != null) {
                if (testResult.isSuccess) {
                    sb.appendLine("  ✓ TESTED & VERIFIED ON PHYSICAL HARDWARE")
                    sb.appendLine("    Result: ${testResult.details}")
                } else {
                    sb.appendLine("  ✗ TESTED BUT FAILED ON HARDWARE")
                    sb.appendLine("    Reason: ${testResult.details}")
                }
            } else {
                sb.appendLine("  ○ NOT TESTED YET")
                sb.appendLine("    (Capability advertised by HAL; no physical shutter capture executed yet in this session)")
            }

            // Standard JPEG Stream Sizes
            sb.appendLine("Standard JPEG Output Sizes (${cam.standardJpegSizes.size}):")
            cam.standardJpegSizes.take(5).forEach {
                val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                sb.appendLine("  • ${it.width} × ${it.height} (${String.format(Locale.US, "%.2f", mp)} MP)")
            }
            if (cam.standardJpegSizes.size > 5) {
                sb.appendLine("  ... (${cam.standardJpegSizes.size - 5} additional sizes)")
            }

            // High-Resolution Stall Stream Sizes
            if (cam.highResolutionJpegSizes.isNotEmpty()) {
                sb.appendLine("High-Resolution (Stall) Stream JPEG Sizes (${cam.highResolutionJpegSizes.size}):")
                cam.highResolutionJpegSizes.forEach {
                    val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                    sb.appendLine("  ✦ ${it.width} × ${it.height} (${String.format(Locale.US, "%.2f", mp)} MP)")
                }
            }

            // Max-Resolution Stream Sizes (API 31+)
            if (cam.maxResolutionJpegSizes.isNotEmpty()) {
                sb.appendLine("Max-Resolution Stream JPEG Sizes (${cam.maxResolutionJpegSizes.size}):")
                cam.maxResolutionJpegSizes.forEach {
                    val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                    sb.appendLine("  ★ ${it.width} × ${it.height} (${String.format(Locale.US, "%.2f", mp)} MP)")
                }
            }

            // Standard RAW Sizes
            if (cam.standardRawSizes.isNotEmpty()) {
                sb.appendLine("Standard RAW_SENSOR Sizes (${cam.standardRawSizes.size}):")
                cam.standardRawSizes.take(3).forEach {
                    val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                    sb.appendLine("  [RAW] ${it.width} × ${it.height} (${String.format(Locale.US, "%.2f", mp)} MP)")
                }
            }

            // Max-Resolution RAW Sizes
            if (cam.maxResolutionRawSizes.isNotEmpty()) {
                sb.appendLine("Max-Resolution RAW_SENSOR Sizes (${cam.maxResolutionRawSizes.size}):")
                cam.maxResolutionRawSizes.forEach {
                    val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                    sb.appendLine("  [MAX RAW] ${it.width} × ${it.height} (${String.format(Locale.US, "%.2f", mp)} MP)")
                }
            }

            // Technical Sensor Analysis
            if (cam.activeArraySize != null) {
                val activeArea = cam.activeArraySize.width().toLong() * cam.activeArraySize.height().toLong()
                val highestArea = cam.highestGenuineJpegSize.width.toLong() * cam.highestGenuineJpegSize.height.toLong()
                val highestMp = (cam.highestGenuineJpegSize.width.toDouble() * cam.highestGenuineJpegSize.height.toDouble()) / 1_000_000.0

                sb.appendLine("Highest Genuine Output: ${cam.highestGenuineJpegSize.width} × ${cam.highestGenuineJpegSize.height} (${String.format(Locale.US, "%.2f", highestMp)} MP)${if (cam.isHighestGenuineStallStream) " [High-Res Stall Stream]" else " [Standard Stream]"}")

                if (highestArea >= activeArea * 0.85) {
                    sb.appendLine("HAL Stream Architecture Note:")
                    sb.appendLine("  Sensor active array (${cam.activeArraySize.width()} × ${cam.activeArraySize.height()}) is fully accessible via ${if (cam.isHighestGenuineStallStream) "high-resolution stall stream" else "standard stream"}.")
                    sb.appendLine("  StuDO captures at full native resolution (${cam.highestGenuineJpegSize.width} × ${cam.highestGenuineJpegSize.height}) without artificial upscaling or center-cropping.")
                } else if (activeArea > highestArea * 2) {
                    sb.appendLine("HAL Stream Architecture Note:")
                    sb.appendLine("  Active array (${cam.activeArraySize.width()} × ${cam.activeArraySize.height()}) exceeds maximum public stream (${cam.highestGenuineJpegSize.width} × ${cam.highestGenuineJpegSize.height}).")
                    sb.appendLine("  The device HAL operates in hardware-binned mode and does not advertise full-sensor unbinned streams to public Android Camera2 stream configuration maps.")
                }
            }

            // Dynamic Resolution Tiers
            sb.appendLine("Dynamic Capture Resolution Tiers:")
            cam.getDynamicResolutionOptions().forEach { opt ->
                val stallTag = if (opt.isStallStream) " [Stall Stream]" else ""
                sb.appendLine("  • ${opt.title}: ${opt.dimensionsText} (${opt.megapixelsText})$stallTag -> ${opt.description}")
            }

            // OEM Enhancement Assessment
            val oemProfile = oemRegistry.probeActiveEnhancements(context, cam.cameraId, oemMode)
            if (oemProfile.hardwareIspEnhancements.isNotEmpty()) {
                sb.appendLine("OEM ISP Enhancements: [${oemProfile.hardwareIspEnhancements.joinToString(", ")}]")
            }
            if (oemProfile.limitationsNote.isNotBlank()) {
                sb.appendLine("OEM Engine Assessment: ${oemProfile.limitationsNote}")
            }

            sb.appendLine()
        }

        // PHYSICAL SHUTTER CAPTURE & VERIFICATION LOG
        sb.appendLine("==================================================")
        sb.appendLine("PHYSICAL SHUTTER CAPTURE & VERIFICATION LOG")
        sb.appendLine("==================================================")
        if (resolutionCaptureRecords.isEmpty()) {
            sb.appendLine("Status: ○ NO PHYSICAL SHUTTER CAPTURES RECORDED YET IN THIS SESSION")
            sb.appendLine("(Real capture records populate here upon shutter release for each resolution option)")
        } else {
            sb.appendLine("Total Verified Captures in Session: ${resolutionCaptureRecords.size}")
            resolutionCaptureRecords.forEachIndexed { idx, rec ->
                sb.appendLine("--------------------------------------------------")
                sb.appendLine("CAPTURE #${idx + 1}: ${rec.selectedResolutionName} [${rec.selectedResolution.name}]")
                sb.appendLine("  Configured Resolution: ${rec.configuredSize?.let { "${it.width} × ${it.height}" } ?: "Auto"}")
                sb.appendLine("  Actual Saved JPEG: ${rec.savedWidth} × ${rec.savedHeight} (${String.format(Locale.US, "%.2f", rec.savedMegapixels)} MP)")
                sb.appendLine("  File Size on Disk: ${rec.fileSizeBytes} bytes (${String.format(Locale.US, "%.2f MB", rec.fileSizeBytes / (1024.0 * 1024.0))})")
                sb.appendLine("  Capture Pipeline: ${rec.capturePath}")
                sb.appendLine("  Verification: ${if (rec.isSuccess) "✓ SUCCESS (Physically Verified)" else "✗ FAILED"}")
                if (rec.fallbackDetails != null) {
                    sb.appendLine("  Fallback Note: ${rec.fallbackDetails}")
                }
            }
        }

        sb.appendLine("==================================================")
        sb.appendLine("End of STU•D•O Camera Capability Diagnostic Report")
        sb.appendLine("==================================================")
        return sb.toString()
    }
}
