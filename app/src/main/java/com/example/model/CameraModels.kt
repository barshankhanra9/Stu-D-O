package com.example.model

import android.graphics.ColorMatrix
import android.net.Uri
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

enum class CameraMode(
    val displayName: String,
    val isMoreDrawerMode: Boolean = false
) {
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
    NIGHT("NIGHT"),
    PRO("PRO"),
    VIDEO("VIDEO"),
    PANORAMA("PANORAMA", isMoreDrawerMode = true),
    TIMELAPSE("TIMELAPSE", isMoreDrawerMode = true),
    SLOW_MOTION("SLOW-MO", isMoreDrawerMode = true),
    SPORTS("SPORTS", isMoreDrawerMode = true),
    DUAL_PHOTO("DUAL PHOTO", isMoreDrawerMode = true),
    DUAL_VIDEO("DUAL VIDEO", isMoreDrawerMode = true),
    SPOT_COLOR_PHOTO("SPOT PHOTO", isMoreDrawerMode = true),
    SPOT_COLOR_VIDEO("SPOT VIDEO", isMoreDrawerMode = true);

    companion object {
        val primaryDockModes: List<CameraMode>
            get() = listOf(PHOTO, PORTRAIT, NIGHT, PRO, VIDEO)

        val moreDrawerModes: List<CameraMode>
            get() = listOf(
                PANORAMA,
                TIMELAPSE,
                SLOW_MOTION,
                SPORTS,
                DUAL_PHOTO,
                DUAL_VIDEO,
                SPOT_COLOR_PHOTO,
                SPOT_COLOR_VIDEO
            )
    }
}

enum class DualCaptureLayout(val displayName: String, val shortLabel: String) {
    SPLIT_SCREEN("Split Screen", "SPLIT"),
    GLASS_PIP("Glass PiP Card", "PIP"),
    LENS_BUBBLE("Lens Bubble", "BUBBLE")
}

enum class DualSplitAxis {
    VERTICAL_STACK,
    SIDE_BY_SIDE
}

enum class PanoramaDirection(
    val displayLabel: String,
    val arrowSymbol: String
) {
    AUTO_DETECTING("AUTO-DETECTING", "↔"),
    LEFT_TO_RIGHT("LEFT → RIGHT", "→"),
    RIGHT_TO_LEFT("RIGHT → LEFT", "←"),
    BOTTOM_TO_TOP("BOTTOM → TOP", "↑"),
    TOP_TO_BOTTOM("TOP → BOTTOM", "↓");

    val isHorizontal: Boolean
        get() = this == LEFT_TO_RIGHT || this == RIGHT_TO_LEFT || this == AUTO_DETECTING

    val isVertical: Boolean
        get() = this == BOTTOM_TO_TOP || this == TOP_TO_BOTTOM

    val isLocked: Boolean
        get() = this != AUTO_DETECTING
}

enum class SpotColorPreset(
    val displayName: String,
    val color: Color,
    val argb: Int,
    val hueDegrees: Float,
    val saturation: Float
) {
    RED("Red", Color(0xFFE03C31), 0xFFE03C31.toInt(), 4f, 0.78f),
    CHAMPAGNE_GOLD("Champagne Gold", Color(0xFFE2B144), 0xFFE2B144.toInt(), 42f, 0.70f),
    BLUE("Blue", Color(0xFF2F80ED), 0xFF2F80ED.toInt(), 214f, 0.80f),
    GREEN("Green", Color(0xFF10B981), 0xFF10B981.toInt(), 160f, 0.91f)
}

@Immutable
data class SpotColorLoupeState(
    val isVisible: Boolean = false,
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.5f,
    val sampledColorArgb: Int = SpotColorPreset.CHAMPAGNE_GOLD.argb,
    val sampledHueDegrees: Float = SpotColorPreset.CHAMPAGNE_GOLD.hueDegrees,
    val sampledSaturation: Float = SpotColorPreset.CHAMPAGNE_GOLD.saturation,
    val sampledHex: String = "#E2B144",
    val timestampMs: Long = 0L
)

enum class NightExposureMode(
    val displayName: String,
    val burstFrameCount: Int,
    val baseDurationSeconds: Float
) {
    AUTO("Auto", 4, 2.0f),
    MAX("Max", 8, 3.5f)
}

enum class NightCaptureEngine(val displayName: String, val shortBadge: String) {
    HARDWARE_EXTENSION("OEM Night", "OEM"),
    MULTI_FRAME_STACK("Multi-Frame Stack", "STACK")
}

enum class PortraitDepthSource(val displayName: String, val badgeLabel: String) {
    HARDWARE_DEPTH("Hardware Depth", "HW DEPTH"),
    AI_SEGMENTATION("AI Portrait Depth", "AI DEPTH"),
    HYBRID("Hybrid HW + AI", "HYBRID")
}

enum class PortraitQualityTier(
    val displayName: String,
    val previewMaxDim: Int,
    val previewMinIntervalNs: Long,
    val enableLivePreviewBokeh: Boolean
) {
    HIGH("High", 480, 75_000_000L, true),
    BALANCED("Balanced", 360, 125_000_000L, true),
    EFFICIENT("Capture Only", 320, 220_000_000L, false)
}

enum class PortraitPreviewStrategy(val displayName: String) {
    CHECKING("Detecting"),
    NATIVE_OEM_BOKEH("OEM Bokeh"),
    UNIVERSAL_GL_SHADER("GL Bokeh")
}

enum class PortraitCaptureTier(val displayName: String, val badgeLabel: String) {
    CAMERA_X_BOKEH("CameraX OEM Bokeh", "OEM BOKEH"),
    HARDWARE_DEPTH16("Hardware DEPTH16", "DEPTH16"),
    MLKIT_SUBJECT_SEGMENTATION("ML Kit Subject AI", "SUBJECT AI"),
    MLKIT_SELFIE_SEGMENTATION("ML Kit Offline AI", "OFFLINE AI"),
    SOFTWARE_FALLBACK("Portrait Software Depth", "SOFTWARE")
}

enum class PortraitSubjectModelStatus {
    UNCHECKED,
    CHECKING,
    DOWNLOADING,
    READY,
    UNAVAILABLE
}

object PortraitApertureFormatter {
    fun blurIntensityToFStop(blurIntensity: Float): Float {
        val clamped = blurIntensity.coerceIn(0f, 1f)
        // Smooth logarithmic aperture scale from f/16.0 (0% blur) down to f/1.4 (100% blur)
        return (16.0 * Math.pow((1.4 / 16.0), clamped.toDouble())).toFloat()
    }

    fun formatFStop(blurIntensity: Float): String {
        val f = blurIntensityToFStop(blurIntensity)
        return if (f >= 10f) {
            String.format(java.util.Locale.US, "f/%.0f", f)
        } else {
            String.format(java.util.Locale.US, "f/%.1f", f)
        }
    }
}

@Immutable
data class PostCapturePortraitTarget(
    val galleryUri: Uri,
    val originalId: String,
    val originalFilePath: String,
    val depthMapFilePath: String,
    val alphaMatteFilePath: String,
    val width: Int,
    val height: Int,
    val blurIntensity: Float,
    val focusX: Float,
    val focusY: Float,
    val depthSource: PortraitDepthSource,
    val watermarkConfig: WatermarkConfig,
    val metadata: com.example.util.RealCameraMetadata = com.example.util.RealCameraMetadata()
)

enum class ActiveCameraPanel {
    NONE,
    FILTERS,
    QUICK_SETTINGS,
    VIDEO_SETTINGS
}

enum class HistogramDisplayMode(val label: String) {
    LUMA("LUMA"),
    RGB("RGB")
}

@Immutable
data class HistogramData(
    val lumaBins: List<Float> = emptyList(),
    val redBins: List<Float> = emptyList(),
    val greenBins: List<Float> = emptyList(),
    val blueBins: List<Float> = emptyList(),
    val shadowClipFraction: Float = 0f,
    val highlightClipFraction: Float = 0f
) {
    val isShadowClipping: Boolean get() = shadowClipFraction > CLIP_THRESHOLD
    val isHighlightClipping: Boolean get() = highlightClipFraction > CLIP_THRESHOLD
    val hasData: Boolean get() = lumaBins.size >= 2

    companion object {
        const val CLIP_THRESHOLD = 0.02f
        val Empty = HistogramData()
    }
}

enum class CaptureAspectRatio(
    val displayName: String,
    val cameraXRatio: Int,
    val widthRatio: Float,
    val heightRatio: Float
) {
    RATIO_4_3("4:3", AspectRatio.RATIO_4_3, 3f, 4f),
    RATIO_16_9("16:9", AspectRatio.RATIO_16_9, 9f, 16f),
    RATIO_1_1("1:1", AspectRatio.RATIO_4_3, 1f, 1f),
    RATIO_FULL("FULL", AspectRatio.RATIO_16_9, 0f, 0f)
}

enum class FlashMode(val displayName: String) {
    AUTO("Auto"),
    ON("On"),
    OFF("Off"),
    TORCH("Torch");

    fun toCameraXFlashMode(): Int {
        return when (this) {
            AUTO -> ImageCapture.FLASH_MODE_AUTO
            ON -> ImageCapture.FLASH_MODE_ON
            OFF -> ImageCapture.FLASH_MODE_OFF
            TORCH -> ImageCapture.FLASH_MODE_OFF
        }
    }
}

enum class ScreenFlashMode(val displayName: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On")
}

enum class GridOption(val displayName: String, val shortLabel: String) {
    OFF("Off", "OFF"),
    THIRDS("Rule of Thirds", "3×3"),
    FOUR_BY_FOUR("4×4 Grid", "4×4"),
    DIAGONAL("Diagonal + Cross", "Diag"),
    GOLDEN_RATIO("Golden Ratio", "Φ"),
    GOLDEN_SPIRAL("Fibonacci Spiral", "Spiral"),
    SQUARE("Square Frame", "1:1"),
    CENTER_CROSS("Center Reticle", "Cross"),
    CINEMA_239("2.39:1 Cinema", "2.39:1")
}

enum class CaptureTimer(val displayName: String, val seconds: Int) {
    OFF("Off", 0),
    SEC_3("3s", 3),
    SEC_5("5s", 5),
    SEC_10("10s", 10),
    CUSTOM("Custom", 15);

    fun effectiveSeconds(customSeconds: Int): Int {
        return if (this == CUSTOM) {
            customSeconds.coerceIn(MIN_CUSTOM_SECONDS, MAX_CUSTOM_SECONDS)
        } else {
            seconds
        }
    }

    companion object {
        const val MIN_CUSTOM_SECONDS = 1
        const val MAX_CUSTOM_SECONDS = 300
        const val DEFAULT_CUSTOM_SECONDS = 15

        fun formatDuration(seconds: Int): String {
            val clamped = seconds.coerceIn(MIN_CUSTOM_SECONDS, MAX_CUSTOM_SECONDS)
            return when {
                clamped >= 60 && clamped % 60 == 0 -> "${clamped / 60}m"
                clamped >= 60 -> "${clamped / 60}m${clamped % 60}s"
                else -> "${clamped}s"
            }
        }
    }
}

enum class CameraFilterCategory(val title: String) {
    ALL("All"),
    FILM("Film"),
    CINEMA("Cinema"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
    MONO("Mono")
}

@Immutable
data class LiveFilterGradingSpec(
    val contrast: Float = 0f,
    val shadowLift: Float = 0f,
    val highlightRolloff: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val isMonochrome: Boolean = false,
    val monoR: Float = 0.299f,
    val monoG: Float = 0.587f,
    val monoB: Float = 0.114f,
    val splitShadowR: Float = 0f,
    val splitShadowG: Float = 0f,
    val splitShadowB: Float = 0f,
    val splitHighlightR: Float = 0f,
    val splitHighlightG: Float = 0f,
    val splitHighlightB: Float = 0f,
    val vignetteStrength: Float = 0f
) {
    fun buildColorMatrix(): ColorMatrix {
        val cm = ColorMatrix()

        // 1. Monochrome or saturation + moderate vibrance approximation for matrix fallback paths
        if (isMonochrome) {
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        monoR, monoG, monoB, 0f, 0f,
                        monoR, monoG, monoB, 0f, 0f,
                        monoR, monoG, monoB, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        } else {
            val effSat = (1f + saturation + vibrance * 0.48f).coerceIn(0f, 1.85f)
            if (kotlin.math.abs(effSat - 1f) > 0.005f) {
                val satCm = ColorMatrix().apply { setSaturation(effSat) }
                cm.postConcat(satCm)
            }
        }

        // 2. White Balance (temperature + tint) + subtle split tone bias
        val rGain = (1f + temperature * 0.18f + tint * 0.08f + splitHighlightR * 0.25f).coerceIn(0.6f, 1.45f)
        val gGain = (1f + temperature * 0.03f - tint * 0.14f + splitHighlightG * 0.25f).coerceIn(0.6f, 1.45f)
        val bGain = (1f - temperature * 0.20f + tint * 0.08f + splitHighlightB * 0.25f).coerceIn(0.6f, 1.45f)

        // 3. Contrast & shadow matte lift
        val c = (1f + contrast * 0.52f).coerceIn(0.55f, 1.65f)
        val lift = shadowLift * 255f * 0.65f
        val offset = (1f - c) * 128f + lift

        val rOff = offset + splitShadowR * 36f
        val gOff = offset + splitShadowG * 36f
        val bOff = offset + splitShadowB * 36f

        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    rGain * c, 0f, 0f, 0f, rOff,
                    0f, gGain * c, 0f, 0f, gOff,
                    0f, 0f, bGain * c, 0f, bOff,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return cm
    }
}

enum class CameraFilter(
    val displayName: String,
    val subtitle: String,
    val category: CameraFilterCategory,
    val tintColor: Color,
    val secondaryTintColor: Color,
    val gradingSpec: LiveFilterGradingSpec
) {
    NATURAL(
        displayName = "Natural",
        subtitle = "Clean True Tone",
        category = CameraFilterCategory.ALL,
        tintColor = Color(0xFFE0E0E0),
        secondaryTintColor = Color(0xFFB0BEC5),
        gradingSpec = LiveFilterGradingSpec()
    ),
    LEICA_VIVID(
        displayName = "Vivid Pro",
        subtitle = "Crisp Micro-Contrast",
        category = CameraFilterCategory.PORTRAIT,
        tintColor = Color(0xFFFF7043),
        secondaryTintColor = Color(0xFF42A5F5),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.20f,
            highlightRolloff = 0.10f,
            saturation = 0.10f,
            vibrance = 0.28f,
            temperature = 0.04f,
            splitShadowR = -0.02f,
            splitShadowG = 0.01f,
            splitShadowB = 0.04f,
            splitHighlightR = 0.04f,
            splitHighlightG = 0.02f,
            vignetteStrength = 0.10f
        )
    ),
    KODAK_PORTRA(
        displayName = "Portra 400",
        subtitle = "Natural Skin & Soft Tone",
        category = CameraFilterCategory.PORTRAIT,
        tintColor = Color(0xFFFFCC80),
        secondaryTintColor = Color(0xFF80CBC4),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.08f,
            shadowLift = 0.03f,
            highlightRolloff = 0.18f,
            saturation = -0.05f,
            vibrance = 0.20f,
            temperature = 0.12f,
            tint = 0.04f,
            splitShadowR = -0.02f,
            splitShadowG = 0.03f,
            splitShadowB = 0.04f,
            splitHighlightR = 0.08f,
            splitHighlightG = 0.05f,
            splitHighlightB = -0.03f,
            vignetteStrength = 0.08f
        )
    ),
    KODAK_GOLD(
        displayName = "Gold 200",
        subtitle = "Warm 35mm Sunlit Film",
        category = CameraFilterCategory.FILM,
        tintColor = Color(0xFFFFB300),
        secondaryTintColor = Color(0xFFFF7043),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.14f,
            shadowLift = 0.02f,
            highlightRolloff = 0.12f,
            saturation = 0.08f,
            vibrance = 0.22f,
            temperature = 0.22f,
            splitShadowR = 0.04f,
            splitShadowG = 0.02f,
            splitShadowB = -0.05f,
            splitHighlightR = 0.11f,
            splitHighlightG = 0.06f,
            splitHighlightB = -0.08f,
            vignetteStrength = 0.12f
        )
    ),
    FUJI_CLASSIC(
        displayName = "Chrome",
        subtitle = "Editorial Muted Steel",
        category = CameraFilterCategory.FILM,
        tintColor = Color(0xFF80CBC4),
        secondaryTintColor = Color(0xFF78909C),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.22f,
            shadowLift = 0.03f,
            highlightRolloff = 0.16f,
            saturation = -0.20f,
            vibrance = 0.12f,
            temperature = -0.06f,
            tint = -0.04f,
            splitShadowR = -0.04f,
            splitShadowG = 0.03f,
            splitShadowB = 0.06f,
            splitHighlightR = 0.04f,
            splitHighlightG = 0.03f,
            splitHighlightB = -0.02f,
            vignetteStrength = 0.14f
        )
    ),
    FUJI_VELVIA(
        displayName = "Velvia 50",
        subtitle = "Deep Scenic Chromatic",
        category = CameraFilterCategory.LANDSCAPE,
        tintColor = Color(0xFF26A69A),
        secondaryTintColor = Color(0xFF29B6F6),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.26f,
            highlightRolloff = 0.10f,
            saturation = 0.18f,
            vibrance = 0.36f,
            tint = 0.04f,
            splitShadowR = -0.03f,
            splitShadowB = 0.06f,
            splitHighlightR = 0.05f,
            splitHighlightG = 0.03f,
            vignetteStrength = 0.12f
        )
    ),
    CINESTILL_800T(
        displayName = "800T Night",
        subtitle = "Tungsten & Neon Cyan",
        category = CameraFilterCategory.CINEMA,
        tintColor = Color(0xFF26C6DA),
        secondaryTintColor = Color(0xFFFF8A65),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.24f,
            shadowLift = 0.02f,
            highlightRolloff = 0.14f,
            saturation = 0.04f,
            vibrance = 0.22f,
            temperature = -0.24f,
            tint = -0.06f,
            splitShadowR = -0.07f,
            splitShadowG = 0.04f,
            splitShadowB = 0.12f,
            splitHighlightR = 0.10f,
            splitHighlightG = 0.03f,
            splitHighlightB = -0.05f,
            vignetteStrength = 0.22f
        )
    ),
    CINEMATIC(
        displayName = "Cinematic",
        subtitle = "Teal & Orange Grade",
        category = CameraFilterCategory.CINEMA,
        tintColor = Color(0xFFFF7043),
        secondaryTintColor = Color(0xFF00897B),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.28f,
            highlightRolloff = 0.14f,
            saturation = 0.04f,
            vibrance = 0.24f,
            temperature = 0.08f,
            splitShadowR = -0.08f,
            splitShadowG = 0.04f,
            splitShadowB = 0.11f,
            splitHighlightR = 0.12f,
            splitHighlightG = 0.04f,
            splitHighlightB = -0.08f,
            vignetteStrength = 0.18f
        )
    ),
    VINTAGE(
        displayName = "Vintage",
        subtitle = "Kodachrome Amber",
        category = CameraFilterCategory.FILM,
        tintColor = Color(0xFFFFB74D),
        secondaryTintColor = Color(0xFF8D6E63),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.12f,
            shadowLift = 0.07f,
            highlightRolloff = 0.18f,
            saturation = -0.10f,
            temperature = 0.20f,
            tint = 0.05f,
            splitShadowR = 0.05f,
            splitShadowG = 0.02f,
            splitShadowB = -0.04f,
            splitHighlightR = 0.11f,
            splitHighlightG = 0.07f,
            splitHighlightB = -0.07f,
            vignetteStrength = 0.20f
        )
    ),
    MOODY(
        displayName = "Moody",
        subtitle = "Deep Slate Shadows",
        category = CameraFilterCategory.CINEMA,
        tintColor = Color(0xFF64B5F6),
        secondaryTintColor = Color(0xFF263238),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.30f,
            shadowLift = 0.03f,
            highlightRolloff = 0.16f,
            saturation = -0.24f,
            temperature = -0.14f,
            splitShadowR = -0.06f,
            splitShadowG = -0.01f,
            splitShadowB = 0.10f,
            splitHighlightR = 0.04f,
            splitHighlightG = 0.03f,
            splitHighlightB = 0.01f,
            vignetteStrength = 0.26f
        )
    ),
    GOLDEN_HOUR(
        displayName = "Golden Hr",
        subtitle = "Sunlit Honey & Glow",
        category = CameraFilterCategory.LANDSCAPE,
        tintColor = Color(0xFFFFCA28),
        secondaryTintColor = Color(0xFFFF8F00),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.12f,
            highlightRolloff = 0.15f,
            saturation = 0.10f,
            vibrance = 0.25f,
            temperature = 0.26f,
            tint = 0.04f,
            splitShadowR = 0.04f,
            splitShadowG = 0.01f,
            splitShadowB = -0.04f,
            splitHighlightR = 0.13f,
            splitHighlightG = 0.07f,
            splitHighlightB = -0.08f,
            vignetteStrength = 0.10f
        )
    ),
    BW(
        displayName = "Silver B&W",
        subtitle = "High Clarity Mono",
        category = CameraFilterCategory.MONO,
        tintColor = Color(0xFFEEEEEE),
        secondaryTintColor = Color(0xFF757575),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.32f,
            highlightRolloff = 0.10f,
            isMonochrome = true,
            monoR = 0.33f,
            monoG = 0.56f,
            monoB = 0.11f,
            vignetteStrength = 0.18f
        )
    ),
    TRI_X_400(
        displayName = "Tri-X 400",
        subtitle = "Street Contrast Noir",
        category = CameraFilterCategory.MONO,
        tintColor = Color(0xFFFAFAFA),
        secondaryTintColor = Color(0xFF212121),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.44f,
            highlightRolloff = 0.08f,
            isMonochrome = true,
            monoR = 0.44f,
            monoG = 0.46f,
            monoB = 0.10f,
            vignetteStrength = 0.24f
        )
    ),
    SEPIA_NOIR(
        displayName = "Platinum",
        subtitle = "Warm Archival Silver",
        category = CameraFilterCategory.MONO,
        tintColor = Color(0xFFD7CCC8),
        secondaryTintColor = Color(0xFF5D4037),
        gradingSpec = LiveFilterGradingSpec(
            contrast = 0.22f,
            shadowLift = 0.04f,
            highlightRolloff = 0.14f,
            isMonochrome = true,
            monoR = 0.31f,
            monoG = 0.57f,
            monoB = 0.12f,
            splitShadowR = 0.04f,
            splitShadowG = 0.02f,
            splitShadowB = -0.02f,
            splitHighlightR = 0.07f,
            splitHighlightG = 0.05f,
            splitHighlightB = 0.01f,
            vignetteStrength = 0.20f
        )
    );

    val matrixArray: FloatArray?
        get() = if (this == NATURAL) null else gradingSpec.buildColorMatrix().array

    fun toAndroidColorMatrix(): ColorMatrix? {
        if (this == NATURAL) return null
        return gradingSpec.buildColorMatrix()
    }
}

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val displayName: String,
    val dateAdded: Long,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val burstGroupId: String? = null,
    val burstFrameIndex: Int = 0,
    val burstSharpnessScore: Double = 0.0,
    val isBurstBestShot: Boolean = false
)

@Immutable
data class BinMediaItem(
    val id: String,
    val originalUriString: String,
    val binFilePath: String,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val dateAddedSeconds: Long = 0L,
    val deletedAtMillis: Long = 0L,
    val relativePath: String = if (isVideo) "Movies/StuDO" else "Pictures/StuDO"
) {
    val binUri: Uri
        get() = Uri.fromFile(java.io.File(binFilePath))
}

data class PhotoDetails(
    val uri: Uri,
    val title: String,
    val dateTaken: String,
    val dimensions: String,
    val fileSize: String,
    val path: String,
    val mimeType: String,
    val isVideo: Boolean = false,
    val duration: String? = null
)

enum class PhotoResolution(val displayName: String, val description: String) {
    ULTRA_RES("Ultra High Resolution", "Hardware unbinned sensor mode when advertised by camera HAL"),
    MAX("Maximum Quality", "Highest genuine resolution advertised for this sensor"),
    HIGH_12MP("High Quality", "Balanced sharpness and responsive capture"),
    STANDARD_8MP("Standard (Efficient)", "Faster processing and compact storage")
}

@Immutable
data class DynamicResolutionOption(
    val resolution: PhotoResolution,
    val title: String,
    val size: android.util.Size,
    val width: Int = size.width,
    val height: Int = size.height,
    val megapixels: Double = (size.width.toDouble() * size.height.toDouble()) / 1_000_000.0,
    val megapixelsText: String = String.format(java.util.Locale.US, "%.2f MP", (size.width.toDouble() * size.height.toDouble()) / 1_000_000.0),
    val dimensionsText: String = "${size.width} × ${size.height}",
    val isStallStream: Boolean = false,
    val description: String
)

enum class CapturePriority(val displayName: String, val shortLabel: String, val description: String) {
    QUALITY("Hi-Res Detail", "Hi-Res", "Combines multiple frames for cleaner shadows, reduced noise & richer dynamic range"),
    LATENCY("Standard (Default)", "Standard", "Instant zero-delay shutter capture at full resolution")
}

enum class RawCaptureMode(val displayName: String, val description: String) {
    OFF("Off", "Capture standard JPEG only"),
    JPEG_AND_DNG("JPEG + RAW (DNG)", "Save both JPEG photo and full RAW DNG"),
    DNG_ONLY("RAW (DNG) Only", "Save authentic DNG digital negative only")
}

enum class WatermarkStyle(
    val displayName: String,
    val subtitle: String,
    val tag: String
) {
    LEICA_FRAME("Leica White Border", "White border with StuDO emblem & clean metadata", "LEICA"),
    GLASS_FRAME("Premium Glass Frame", "Translucent glass frame, depth blur & manufacturer logo bar", "GLASS"),
    HASSELBLAD("Studio Film Frame", "Dark frame with camera badge & orange timestamp", "HASSEL"),
    CYBERPUNK("Cyberpunk HUD", "Neon coordinates, digital grid & tech tag", "CYBER"),
    RETRO_90S("Retro '90s Stamp", "Classic glowing amber digital clock stamp", "RETRO"),
    STUDIO_BRAND("STU•D•O Monogram", "Clean modern studio typography & signature", "STUDIO"),
    MINIMAL_SIGNATURE("Minimal Signature", "Understated photographer signature & date", "SIGNATURE"),
    METADATA_STRIP("Camera Metadata Strip", "Film strip border with full optical specs", "STRIP"),
    CUSTOM("Custom Studio Design", "User-customised layout and styling", "CUSTOM")
}

enum class WatermarkPosition(val displayName: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_CENTER("Bottom Center"),
    TOP_RIGHT("Top Right"),
    TOP_LEFT("Top Left"),
    FRAME_BORDER("Bottom Frame Bar"),
    CUSTOM_COORDS("Custom Placement")
}

enum class WatermarkFont(val displayName: String) {
    SANS_SERIF("Sans-Serif"),
    SERIF("Classic Serif"),
    MONOSPACE("Tech Monospace")
}

enum class WatermarkLogoType(val displayName: String) {
    DEVICE_MANUFACTURER("Device OEM Logo"),
    APP_ICON("StuDO Logo"),
    CUSTOM("Custom Upload"),
    NONE("No Logo")
}

enum class WatermarkTextAlignment(val displayName: String) {
    START("Left"),
    CENTER("Center"),
    END("Right")
}

enum class WatermarkLogoAlignment(val displayName: String) {
    START("Left"),
    TOP("Top"),
    END("Right")
}

@Immutable
data class WatermarkConfig(
    val isEnabled: Boolean = false,
    val style: WatermarkStyle = WatermarkStyle.LEICA_FRAME,
    val customText: String = "Shot on STU•D•O",
    val secondaryText: String = "OPTICAL SYSTEM · ULTRA HD",
    val position: WatermarkPosition = WatermarkPosition.FRAME_BORDER,
    val customOffsetX: Float = 0.85f,
    val customOffsetY: Float = 0.92f,
    // Typography
    val font: WatermarkFont = WatermarkFont.SANS_SERIF,
    val isBold: Boolean = true,
    val fontSizeScale: Float = 1.0f,
    val textColorHex: String = "#FFFFFF",
    val letterSpacing: Float = 0.05f,
    val hasShadow: Boolean = true,
    val textOpacity: Float = 1.0f,
    val lineSpacing: Float = 1.15f,
    val textAlignment: WatermarkTextAlignment = WatermarkTextAlignment.START,
    // Logo
    val logoType: WatermarkLogoType = WatermarkLogoType.APP_ICON,
    val customLogoUri: String? = null,
    val logoScale: Float = 1.0f,
    val logoOpacity: Float = 1.0f,
    val logoSpacingDp: Int = 12,
    val logoAlignment: WatermarkLogoAlignment = WatermarkLogoAlignment.START,
    // Appearance & Background
    val backgroundOpacity: Float = 1.0f,
    val backgroundColorHex: String = "#FFFFFF",
    val borderThicknessDp: Int = 0,
    val cornerRadiusDp: Int = 0,
    val paddingDp: Int = 16,
    val rotationDegrees: Float = 0.0f,
    val marginScale: Float = 1.0f,
    // Information displayed
    val showManufacturer: Boolean = true,
    val showDateTime: Boolean = true,
    val showDeviceModel: Boolean = true,
    val showLensInfo: Boolean = true,
    val showExifSpecs: Boolean = true,
    val showResolution: Boolean = false
)

@Immutable
data class WatermarkPreset(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val config: WatermarkConfig
)

enum class WatermarkCacheLimit(val displayName: String, val limitBytes: Long) {
    MB_250("250 MB", 250L * 1024L * 1024L),
    MB_500("500 MB", 500L * 1024L * 1024L),
    GB_1("1 GB", 1L * 1024L * 1024L * 1024L),
    GB_2("2 GB", 2L * 1024L * 1024L * 1024L),
    GB_5("5 GB", 5L * 1024L * 1024L * 1024L),
    GB_10("10 GB", 10L * 1024L * 1024L * 1024L)
}

@Immutable
data class PrivateOriginalStorageStats(
    val maxBytes: Long = WatermarkCacheLimit.GB_1.limitBytes,
    val usedBytes: Long = 0L,
    val originalCount: Int = 0
)

@Immutable
data class PostCaptureWatermarkTarget(
    val galleryUri: Uri,
    val originalId: String,
    val originalFilePath: String,
    val width: Int,
    val height: Int,
    val associatedConfig: WatermarkConfig,
    val iso: String? = null,
    val shutterSpeed: String? = null,
    val aperture: String? = null,
    val focalLength: String? = null,
    val dateTimeFormatted: String? = null,
    val deviceModel: String? = null,
    val lensInfo: String? = null,
    val resolutionText: String? = null,
    val manufacturer: String? = null,
    val modelOnly: String? = null
)

@Immutable
data class EditorWatermarkTarget(
    val sessionId: String,
    val sourceUri: Uri,
    val previewFilePath: String,
    val width: Int,
    val height: Int,
    val initialConfig: WatermarkConfig,
    val isImportedPhoto: Boolean = false,
    val metadata: com.example.util.RealCameraMetadata = com.example.util.RealCameraMetadata()
)

@Immutable
data class PendingEditorWatermarkResult(
    val eventId: Long,
    val config: WatermarkConfig
)

enum class VideoQualityOption(val displayName: String, val shortLabel: String) {
    QUALITY_2160P("4K UHD (2160p)", "4K"),
    QUALITY_1080P("FHD (1080p)", "1080p"),
    QUALITY_720P("HD (720p)", "720p"),
    QUALITY_480P("SD (480p)", "480p")
}

enum class VideoFpsOption(val fps: Int, val displayName: String, val shortLabel: String) {
    FPS_AUTO(0, "Auto FPS", "AUTO"),
    FPS_24(24, "24 FPS (Cinema)", "24"),
    FPS_30(30, "30 FPS", "30"),
    FPS_60(60, "60 FPS", "60"),
    FPS_120(120, "120 FPS (Slow-Mo)", "120")
}

enum class VideoCodecOption(val displayName: String, val shortLabel: String, val mimeType: String) {
    H264("H.264 / AVC", "H.264", "video/avc"),
    HEVC("H.265 / HEVC", "H.265", "video/hevc")
}

enum class VolumeKeyAction(val displayName: String) {
    SHUTTER("Shutter (Photo / Record)"),
    ZOOM("Zoom In / Out"),
    SYSTEM("System Volume")
}

enum class ProControlTab {
    NONE,
    ISO,
    SHUTTER,
    EV,
    FOCUS,
    WB
}

enum class FocusPeakingColor(
    val displayName: String,
    val color: Color,
    val argb: Int
) {
    CYAN("Cyan", Color(0xFF22D3EE), 0xFF22D3EE.toInt()),
    GOLD("Gold", Color(0xFFFACC15), 0xFFFACC15.toInt()),
    RED("Red", Color(0xFFFF3B30), 0xFFFF3B30.toInt())
}

enum class FocusPeakingSensitivity(
    val displayName: String,
    val shortLabel: String,
    val gradientThreshold: Int
) {
    LOW("Low", "Low", 215),
    MEDIUM("Medium", "Med", 145),
    HIGH("High", "High", 88)
}

enum class ZebraThreshold(
    val displayName: String,
    val ireLabel: String,
    val lumaThreshold: Int
) {
    IRE_90("90%", "90% IRE", 230),
    IRE_95("95%", "95% IRE", 242),
    IRE_100("100%", "100% IRE", 250)
}

enum class ProAssistPopover {
    NONE,
    FOCUS_PEAKING,
    ZEBRA
}

enum class ProWhitebalanceMode(
    val displayName: String,
    val camera2Mode: Int,
    val kelvinText: String,
    val defaultKelvin: Int? = null
) {
    AUTO("Auto", 1, "Auto", null),
    DAYLIGHT("Daylight", 5, "5500K", 5500),
    CLOUDY("Cloudy", 6, "6500K", 6500),
    SHADE("Shade", 8, "7500K", 7500),
    INCANDESCENT("Tungsten", 2, "3000K", 3000),
    FLUORESCENT("Fluorescent", 3, "4000K", 4000)
}

/**
 * Generates exact hardware-bounded 1/3-stop photographic ranges for Pro Mode dials.
 */
object ProHardwareRanges {
    private val STANDARD_ISO_THIRD_STOPS = listOf(
        25, 32, 40, 50, 64, 80,
        100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600,
        2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000,
        25600, 32000, 40000, 51200, 64000, 80000, 102400
    )

    // Standard photographic 1/3-stop shutter speeds from 1/32000s up to 32s (in nanoseconds), strictly ascending (fastest -> slowest).
    private val STANDARD_SHUTTER_STOPS_NANOS: List<Long> = listOf(
        1_000_000_000L / 32000L,
        1_000_000_000L / 25000L,
        1_000_000_000L / 20000L,
        1_000_000_000L / 16000L,
        1_000_000_000L / 12000L,
        1_000_000_000L / 8000L,
        1_000_000_000L / 6400L,
        1_000_000_000L / 5000L,
        1_000_000_000L / 4000L,
        1_000_000_000L / 3200L,
        1_000_000_000L / 2500L,
        1_000_000_000L / 2000L,
        1_000_000_000L / 1600L,
        1_000_000_000L / 1250L,
        1_000_000_000L / 1000L,
        1_000_000_000L / 800L,
        1_000_000_000L / 640L,
        1_000_000_000L / 500L,
        1_000_000_000L / 400L,
        1_000_000_000L / 320L,
        1_000_000_000L / 250L,
        1_000_000_000L / 200L,
        1_000_000_000L / 160L,
        1_000_000_000L / 125L,
        1_000_000_000L / 100L,
        1_000_000_000L / 80L,
        1_000_000_000L / 60L,
        1_000_000_000L / 50L,
        1_000_000_000L / 40L,
        1_000_000_000L / 30L,
        1_000_000_000L / 25L,
        1_000_000_000L / 20L,
        1_000_000_000L / 15L,
        1_000_000_000L / 13L,
        1_000_000_000L / 10L,
        1_000_000_000L / 8L,
        1_000_000_000L / 6L,
        1_000_000_000L / 5L,
        1_000_000_000L / 4L,
        1_000_000_000L / 3L,
        400_000_000L,
        500_000_000L,
        600_000_000L,
        800_000_000L,
        1_000_000_000L,
        1_300_000_000L,
        1_600_000_000L,
        2_000_000_000L,
        2_500_000_000L,
        3_200_000_000L,
        4_000_000_000L,
        5_000_000_000L,
        6_000_000_000L,
        8_000_000_000L,
        10_000_000_000L,
        13_000_000_000L,
        15_000_000_000L,
        20_000_000_000L,
        25_000_000_000L,
        30_000_000_000L,
        32_000_000_000L
    )

    fun generateIsoStops(minIso: Int, maxIso: Int): List<Int> {
        val safeMin = minIso.coerceAtLeast(1)
        val safeMax = maxIso.coerceAtLeast(safeMin)
        if (safeMin == safeMax) return listOf(safeMin)

        val result = mutableListOf(safeMin)
        for (std in STANDARD_ISO_THIRD_STOPS) {
            if (std > safeMin && std < safeMax) {
                val prev = result.last()
                if (std >= (prev * 1.08f).toInt() && std <= (safeMax * 0.93f).toInt()) {
                    result.add(std)
                }
            }
        }
        if (result.last() != safeMax) {
            result.add(safeMax)
        }
        return result
    }

    fun generateShutterStopsNanos(minShutterNanos: Long, maxShutterNanos: Long): List<Long> {
        val safeMin = minShutterNanos.coerceAtLeast(1L)
        val safeMax = maxShutterNanos.coerceAtLeast(safeMin)
        if (safeMin == safeMax) return listOf(safeMin)

        val result = mutableListOf<Long>()
        val firstStd = STANDARD_SHUTTER_STOPS_NANOS.firstOrNull { it in safeMin..safeMax }
        if (firstStd == null || safeMin < (firstStd * 0.94).toLong()) {
            result.add(safeMin)
        }
        for (std in STANDARD_SHUTTER_STOPS_NANOS) {
            if (std in safeMin..safeMax) {
                val prev = result.lastOrNull()
                if (prev == null || std >= (prev * 1.06).toLong()) {
                    result.add(std)
                }
            }
        }
        val last = result.lastOrNull()
        if (last == null) {
            result.add(safeMax)
        } else if (last < safeMax) {
            if (safeMax <= (last * 1.06).toLong() && result.size > 1) {
                result[result.lastIndex] = safeMax
            } else {
                result.add(safeMax)
            }
        }
        return result
    }
}

/**
 * Pure Kotlin Kelvin-to-RGGB color temperature gain mapper for Camera2 manual white balance
 * (`COLOR_CORRECTION_MODE_TRANSFORM_MATRIX` + `RggbChannelVector`).
 */
object ProWhiteBalanceMapper {
    const val MIN_KELVIN = 2000
    const val MAX_KELVIN = 8000
    const val KELVIN_STEP = 100

    fun snapKelvin(kelvin: Int, minK: Int = MIN_KELVIN, maxK: Int = MAX_KELVIN, stepK: Int = KELVIN_STEP): Int {
        val safeMin = minK.coerceAtLeast(1000)
        val safeMax = maxK.coerceAtLeast(safeMin)
        val safeStep = stepK.coerceAtLeast(1)
        val clamped = kelvin.coerceIn(safeMin, safeMax)
        val steps = kotlin.math.round((clamped - safeMin).toDouble() / safeStep.toDouble()).toInt()
        return (safeMin + steps * safeStep).coerceIn(safeMin, safeMax)
    }

    /**
     * Computes balanced (Red, Blue) gains with Green = 1.0f for a given color temperature in Kelvin.
     *
     * Physical behavior:
     * - Low Kelvin (e.g. 2000K-3200K warm tungsten): boosts Blue, lowers Red to neutralize warm light.
     * - Neutral Daylight (~5500K-6500K): near balanced R/G/B reference gains.
     * - High Kelvin (e.g. 7000K-8000K cool shade): boosts Red, lowers Blue to warm cool light.
     */
    fun kelvinToRedBlueGains(kelvin: Int): Pair<Float, Float> {
        val k = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN).toDouble()
        val ill5500 = illuminantRgb(5500.0)
        val illTarget = illuminantRgb(k)

        // Normalized inverse of illuminant normalized to green relative to neutral 5500K daylight
        val refInvR = ill5500.second / ill5500.first
        val refInvB = ill5500.second / ill5500.third

        val rawR = (illTarget.second / illTarget.first) / refInvR
        val rawB = (illTarget.second / illTarget.third) / refInvB

        // Compress extreme low-K blue ratio gracefully so Camera2 ISP stays natural and unclipped
        val redGain = rawR.toFloat().coerceIn(0.65f, 2.40f)
        val blueGain = Math.pow(rawB.coerceIn(0.25, 4.5), 0.72).toFloat().coerceIn(0.55f, 3.20f)
        return redGain to blueGain
    }

    fun toRggbChannelVector(kelvin: Int): android.hardware.camera2.params.RggbChannelVector {
        val (r, b) = kelvinToRedBlueGains(kelvin)
        return android.hardware.camera2.params.RggbChannelVector(r, 1.0f, 1.0f, b)
    }

    fun defaultColorSpaceTransform(): android.hardware.camera2.params.ColorSpaceTransform {
        return android.hardware.camera2.params.ColorSpaceTransform(
            intArrayOf(
                1, 1, 0, 1, 0, 1,
                0, 1, 1, 1, 0, 1,
                0, 1, 0, 1, 1, 1
            )
        )
    }

    private fun illuminantRgb(kelvin: Double): Triple<Double, Double, Double> {
        val temp = kelvin / 100.0
        val r = if (temp <= 66.0) {
            255.0
        } else {
            (329.698727446 * Math.pow(temp - 60.0, -0.1332047592)).coerceIn(20.0, 255.0)
        }
        val g = if (temp <= 66.0) {
            (99.4708025861 * kotlin.math.ln(temp) - 161.1195681661).coerceIn(20.0, 255.0)
        } else {
            (288.1221695283 * Math.pow(temp - 60.0, -0.0755148492)).coerceIn(20.0, 255.0)
        }
        val b = when {
            temp >= 66.0 -> 255.0
            temp <= 19.0 -> 20.0
            else -> (138.5177312231 * kotlin.math.ln(temp - 10.0) - 305.0447927307).coerceIn(20.0, 255.0)
        }
        return Triple(r, g, b)
    }
}

@Immutable
data class ProCameraSettings(
    val iso: Int? = null,
    val shutterSpeedNanos: Long? = null,
    val evCompensation: Int = 0,
    val focusDistance: Float? = null,
    val whiteBalance: ProWhitebalanceMode = ProWhitebalanceMode.AUTO,
    val isManualFocus: Boolean = false,
    val wbKelvin: Int? = null
) {
    val isAuto: Boolean
        get() = iso == null &&
            shutterSpeedNanos == null &&
            evCompensation == 0 &&
            !isManualFocus &&
            whiteBalance == ProWhitebalanceMode.AUTO &&
            wbKelvin == null

    val effectiveWbKelvin: Int?
        get() = wbKelvin ?: whiteBalance.defaultKelvin

    fun formatWhiteBalance(): String {
        return wbKelvin?.let { "${it}K" } ?: whiteBalance.kelvinText
    }

    fun formatShutter(): String {
        val s = shutterSpeedNanos ?: return "AUTO"
        return if (s < 1_000_000_000L) {
            val denom = Math.round(1_000_000_000.0 / s).coerceAtLeast(1L)
            "1/${denom}s"
        } else {
            String.format(java.util.Locale.US, "%.1fs", s / 1_000_000_000.0)
        }
    }
}

@Immutable
data class ProCameraCapabilities(
    val isProSupported: Boolean = true,
    val minIso: Int = 100,
    val maxIso: Int = 3200,
    val supportedIsos: List<Int> = ProHardwareRanges.generateIsoStops(100, 3200),
    val minShutterNanos: Long = 100_000L,
    val maxShutterNanos: Long = 1_000_000_000L,
    val supportedShutterSpeeds: List<Long> = ProHardwareRanges.generateShutterStopsNanos(100_000L, 1_000_000_000L),
    val minFocusDistance: Float = 0f,
    val maxFocusDistance: Float = 10f,
    val isManualFocusSupported: Boolean = true,
    val minEv: Int = -4,
    val maxEv: Int = 4,
    val evStep: Float = 0.5f,
    val supportedAwbModes: List<ProWhitebalanceMode> = ProWhitebalanceMode.values().toList(),
    val minKelvin: Int = ProWhiteBalanceMapper.MIN_KELVIN,
    val maxKelvin: Int = ProWhiteBalanceMapper.MAX_KELVIN,
    val kelvinStep: Int = ProWhiteBalanceMapper.KELVIN_STEP
) {
    val supportedKelvins: List<Int>
        get() = (minKelvin..maxKelvin step kelvinStep.coerceAtLeast(1)).toList()
}

enum class HardwareLensType(val displayName: String) {
    ULTRA_WIDE("Ultra-Wide"),
    MAIN("Wide"),
    TELEPHOTO("Telephoto"),
    MACRO("Macro")
}

@Immutable
data class CameraLensOption(
    val id: String,
    val label: String,
    val lensType: HardwareLensType,
    val cameraId: String,
    val displayMagnification: Float,
    val hardwareMinZoom: Float = 1.0f,
    val hardwareMaxZoom: Float = 8.0f,
    val baseHardwareScale: Float = 1.0f,
    val minDisplayZoom: Float = displayMagnification,
    val maxDisplayZoom: Float = hardwareMaxZoom * baseHardwareScale,
    val focalLengthMm: Float? = null,
    val isSeparatePhysicalCamera: Boolean = false,
    val isCropPreset: Boolean = false,
    val isManualFocusSupported: Boolean = true,
    val minimumFocusDistance: Float = 0f
) {
    fun toHardwareZoom(displayZoom: Float): Float {
        val scale = if (baseHardwareScale > 0.001f) baseHardwareScale else 1.0f
        return (displayZoom / scale).coerceIn(hardwareMinZoom, hardwareMaxZoom)
    }

    fun toDisplayZoom(hardwareZoom: Float): Float {
        val scale = if (baseHardwareScale > 0.001f) baseHardwareScale else 1.0f
        return (hardwareZoom * scale).coerceIn(minDisplayZoom, maxDisplayZoom)
    }
}

@Immutable
data class CameraUiState(
    val isCameraReady: Boolean = false,
    val hasPermission: Boolean = false,
    val permissionPermanentlyDenied: Boolean = false,
    val cameraMode: CameraMode = CameraMode.PHOTO,
    val aspectRatio: CaptureAspectRatio = CaptureAspectRatio.RATIO_4_3,
    val videoAspectRatio: CaptureAspectRatio = CaptureAspectRatio.RATIO_16_9,
    val supportedVideoAspectRatios: List<CaptureAspectRatio> = listOf(CaptureAspectRatio.RATIO_16_9),
    val fullScreenAspectRatio: Float = 9f / 20f,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val hasFrontCamera: Boolean = true,
    val hasBackCamera: Boolean = true,
    val flashMode: FlashMode = FlashMode.OFF,
    val isFlashAvailable: Boolean = false,
    val isTorchActive: Boolean = false,
    val isScreenFlashAvailable: Boolean = false,
    val screenFlashMode: ScreenFlashMode = ScreenFlashMode.OFF,
    val isScreenFlashOverlayVisible: Boolean = false,
    val isScreenFlashLowLightDetected: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 8.0f,
    val availableRearLenses: List<CameraLensOption> = emptyList(),
    val activeRearCameraId: String? = null,
    val activeLensId: String? = null,
    val activeLensType: HardwareLensType = HardwareLensType.MAIN,
    val isCapturing: Boolean = false,
    val isShutterSpinnerVisible: Boolean = false,
    val isSavingMedia: Boolean = false,
    val inFlightCapturesCount: Int = 0,
    val isRecordingVideo: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val isAudioEnabled: Boolean = true,
    val isVideoRecordingSupported: Boolean = true,
    val isVideoStabilizationSupported: Boolean = false,
    val isVideoStabilizationEnabled: Boolean = true,
    val recordingDurationSeconds: Long = 0L,
    val videoFps: VideoFpsOption = VideoFpsOption.FPS_AUTO,
    val supportedVideoQualities: List<VideoQualityOption> = listOf(VideoQualityOption.QUALITY_1080P, VideoQualityOption.QUALITY_720P),
    val supportedVideoFps: List<VideoFpsOption> = listOf(VideoFpsOption.FPS_AUTO, VideoFpsOption.FPS_30),
    val supportedFpsPerQuality: Map<VideoQualityOption, List<VideoFpsOption>> = emptyMap(),
    val supportedVideoCodecs: List<VideoCodecOption> = listOf(VideoCodecOption.H264),
    val shutterFlashTrigger: Long = 0L,
    val thumbnailSaveConfirmTrigger: Long = 0L,
    val lastCapturedUri: Uri? = null,
    val latestMediaItem: MediaItem? = null,
    val focusPoint: Offset? = null,
    val showFocusRing: Boolean = false,
    val isFocusRingDimmed: Boolean = false,
    val exposureResetTrigger: Long = 0L,
    val exposureResetFromIndex: Int = 0,
    val isStreaming: Boolean = false,
    val galleryItems: List<MediaItem> = emptyList(),
    val currentGalleryIndex: Int = 0,
    val isGalleryOpen: Boolean = false,
    val isRecycleBinOpen: Boolean = false,
    val isStuDOBinEnabled: Boolean = true,
    val binItems: List<BinMediaItem> = emptyList(),
    val binCount: Int = 0,
    val selectedQuickPhotoUri: Uri? = null,
    val userMessage: String? = null,
    // Advanced & Pro features
    val selectedFilter: CameraFilter = CameraFilter.NATURAL,
    val activeCameraPanel: ActiveCameraPanel = ActiveCameraPanel.NONE,
    val isFilterSelectorOpen: Boolean = false,
    val selectedGrid: GridOption = GridOption.OFF,
    val selectedTimer: CaptureTimer = CaptureTimer.OFF,
    val customTimerSeconds: Int = CaptureTimer.DEFAULT_CUSTOM_SECONDS,
    val countdownSecondsLeft: Int? = null,
    val isLevelIndicatorEnabled: Boolean = false,
    val deviceRollAngle: Float = 0f,
    val devicePitchAngle: Float = 0f,
    val isDeviceLevel: Boolean = false,
    val exposureIndex: Int = 0,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val exposureStep: Float = 0f,
    val isExposureSupported: Boolean = false,
    val showExposureSlider: Boolean = false,
    val isHistogramEnabled: Boolean = false,
    val histogramMode: HistogramDisplayMode = HistogramDisplayMode.LUMA,
    val isHistogramCollapsed: Boolean = false,
    val isShutterSoundEnabled: Boolean = true,
    val isQuickSettingsOpen: Boolean = false,
    val isVideoSettingsPanelOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    // Persistent Pro Settings
    val photoResolution: PhotoResolution = PhotoResolution.MAX,
    val targetCaptureSize: android.util.Size? = null,
    val hardwareBindAspectRatio: CaptureAspectRatio = CaptureAspectRatio.RATIO_4_3,
    val effectiveOutputSize: android.util.Size? = null,
    val effectiveOutputMegapixels: Double = 0.0,
    val actualConfiguredResolution: android.util.Size? = null,
    val availableResolutionOptions: List<DynamicResolutionOption> = emptyList(),
    val activeResolutionOption: DynamicResolutionOption? = null,
    val rawCaptureMode: RawCaptureMode = RawCaptureMode.OFF,
    val isHdrEnabled: Boolean = false,
    val isHdrCapturing: Boolean = false,
    val hdrCaptureProgress: Float = 0f,
    val watermarkConfig: WatermarkConfig = WatermarkConfig(),
    val isPostCaptureWatermarkEditingEnabled: Boolean = false,
    val isWatermarkCacheLimitConfigured: Boolean = false,
    val watermarkCacheLimit: WatermarkCacheLimit = WatermarkCacheLimit.GB_1,
    val privateOriginalStorageStats: PrivateOriginalStorageStats = PrivateOriginalStorageStats(),
    val postCaptureWatermarkTarget: PostCaptureWatermarkTarget? = null,
    val isPostCaptureSaving: Boolean = false,
    val watermarkOriginalUnavailableMessage: String? = null,
    val watermarkOriginalUnavailableUri: Uri? = null,
    val galleryMediaRevision: Long = 0L,
    val videoQuality: VideoQualityOption = VideoQualityOption.QUALITY_1080P,
    val videoCodec: VideoCodecOption = VideoCodecOption.H264,
    val isSelfieMirrorEnabled: Boolean = true,
    val isSaveLocationEnabled: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val isHapticFeedbackEnabled: Boolean = true,
    val isKeepScreenAwakeEnabled: Boolean = true,
    val volumeKeyAction: VolumeKeyAction = VolumeKeyAction.SHUTTER,
    val capturePriority: CapturePriority = CapturePriority.LATENCY,
    val standardSensorResolutionText: String = "",
    val standardMaxResolutionSize: android.util.Size? = null,
    // Ultra High Resolution & Diagnostics
    val isUhrSupportedOnCurrentLens: Boolean = false,
    val uhrSize: android.util.Size? = null,
    val uhrMegapixels: Double = 0.0,
    val isRawSupportedOnCurrentLens: Boolean = false,
    val isDiagnosticsDialogOpen: Boolean = false,
    val diagnosticReportText: String = "",
    val diagnosticsDashboardData: com.example.data.DiagnosticsDashboardData? = null,
    val isDiagnosticsProbing: Boolean = false,
    val viewfinderRebindKey: Long = 0L,
    // OEM Enhancement Architecture
    val oemEnhancementMode: OemEnhancementMode = OemEnhancementMode.AUTOMATIC,
    val activeOemAdapterName: String = "Universal Android Engine",
    val oemEnhancementSummary: String = "Universal Mode Active",
    // Pro Mode Manual Controls & Visual Assists
    val proSettings: ProCameraSettings = ProCameraSettings(),
    val proCapabilities: ProCameraCapabilities = ProCameraCapabilities(),
    val activeProTab: ProControlTab = ProControlTab.NONE,
    val isFocusPeakingEnabled: Boolean = false,
    val focusPeakingColor: FocusPeakingColor = FocusPeakingColor.CYAN,
    val focusPeakingSensitivity: FocusPeakingSensitivity = FocusPeakingSensitivity.MEDIUM,
    val isZebraStripesEnabled: Boolean = false,
    val zebraThreshold: ZebraThreshold = ZebraThreshold.IRE_95,
    val activeProAssistPopover: ProAssistPopover = ProAssistPopover.NONE,
    // Watermark Studio
    val isWatermarkStudioOpen: Boolean = false,
    val watermarkPresets: List<WatermarkPreset> = emptyList(),
    // Professional Photo Studio Editor
    val isPhotoEditorOpen: Boolean = false,
    val editingPhotoUri: Uri? = null,
    val isEditingPhotoImported: Boolean = false,
    val isExternalEditorLaunch: Boolean = false,
    val externalEditorTempFilePath: String? = null,
    val shouldFinishToCaller: Boolean = false,
    val editorWatermarkTarget: EditorWatermarkTarget? = null,
    val pendingEditorWatermarkResult: PendingEditorWatermarkResult? = null,
    val activeEditorDraft: com.example.editor.PhotoEditorDraft? = null,
    // Active camera/lens physical focal length (from Camera2 LENS_INFO_AVAILABLE_FOCAL_LENGTHS / CaptureResult)
    val activeFocalLengthMm: Float? = null,
    val activeFocalLengthText: String? = null,
    // Dedicated Portrait Mode State
    val portraitBlurIntensity: Float = 0.62f,
    val portraitFocusPointNormalized: Offset? = null,
    val portraitDepthSource: PortraitDepthSource = PortraitDepthSource.AI_SEGMENTATION,
    val isPortraitHardwareDepthSupported: Boolean = false,
    val isPortraitSubjectDetected: Boolean = false,
    val portraitSubjectCount: Int = 0,
    val portraitQualityTier: PortraitQualityTier = PortraitQualityTier.BALANCED,
    val portraitPreviewStrategy: PortraitPreviewStrategy = PortraitPreviewStrategy.CHECKING,
    val portraitCaptureTier: PortraitCaptureTier = PortraitCaptureTier.MLKIT_SELFIE_SEGMENTATION,
    val portraitSubjectModelStatus: PortraitSubjectModelStatus = PortraitSubjectModelStatus.UNCHECKED,
    val portraitSubjectModelProgress: Int = 0,
    val isPortraitLiveBlurPausedByWatchdog: Boolean = false,
    val portraitLiveFps: Float = 0f,
    val postCapturePortraitTarget: PostCapturePortraitTarget? = null,
    val isPortraitEditorOpen: Boolean = false,
    val isPortraitEditorSaving: Boolean = false,
    val portraitSidecarRevision: Long = 0L,
    // Dedicated Night Mode State
    val nightExposureMode: NightExposureMode = NightExposureMode.AUTO,
    val isNightExtensionSupported: Boolean = false,
    val nightCaptureEngine: NightCaptureEngine = NightCaptureEngine.MULTI_FRAME_STACK,
    val nightEstimatedDurationSeconds: Float = 2.0f,
    val isNightCapturing: Boolean = false,
    val nightCaptureProgress: Float = 0f,
    val nightCaptureStatusText: String = "",
    // Liquid Glass MORE Mode Drawer & Specialized Mode States
    val isMoreDrawerExpanded: Boolean = false,
    // Timelapse Mode State
    val timelapseIntervalSeconds: Int = 2,
    val isTimelapseRecording: Boolean = false,
    val timelapseElapsedSeconds: Long = 0L,
    val timelapseFramesCaptured: Int = 0,
    val isTimelapseEncoding: Boolean = false,
    // Slow-Motion Mode State
    val supportedSlowMotionFps: List<Int> = listOf(60),
    val selectedSlowMotionFps: Int = 60,
    val isSlowMotionFallback60: Boolean = true,
    // Panorama Mode State
    val isPanoramaCapturing: Boolean = false,
    val panoramaDirection: PanoramaDirection = PanoramaDirection.AUTO_DETECTING,
    val panoramaFramesCaptured: Int = 0,
    val panoramaMaxFrames: Int = 10,
    val panoramaYawDegrees: Float = 0f,
    val panoramaTiltDegrees: Float = 0f,
    val panoramaSweepAngleDegrees: Float = 0f,
    val panoramaMaxAngleDegrees: Float = 120f,
    val panoramaTargetStepDegrees: Float = 11.0f,
    val panoramaKeepLevelWarning: Boolean = false,
    val isPanoramaStitching: Boolean = false,
    val panoramaStatusText: String = "",
    // Dual Capture Mode State (Front + Rear Concurrent)
    val dualCaptureLayout: DualCaptureLayout = DualCaptureLayout.SPLIT_SCREEN,
    val dualSplitAxis: DualSplitAxis = DualSplitAxis.VERTICAL_STACK,
    val isDualCameraSwapped: Boolean = false,
    val dualPipOffsetNormalized: Offset = Offset(0.74f, 0.28f),
    val isDualCameraSupported: Boolean = true,
    val dualCameraUnsupportedMessage: String? = null,
    val isDualCaptureEncoding: Boolean = false,
    // Spot Color Mode State (Real-time GLSL Color Isolation)
    val spotColorTargetArgb: Int = SpotColorPreset.CHAMPAGNE_GOLD.argb,
    val spotColorHueDegrees: Float = SpotColorPreset.CHAMPAGNE_GOLD.hueDegrees,
    val spotColorSaturation: Float = SpotColorPreset.CHAMPAGNE_GOLD.saturation,
    val spotColorTolerancePercent: Float = 28f,
    val spotColorSelectedPreset: SpotColorPreset? = SpotColorPreset.CHAMPAGNE_GOLD,
    val spotColorLoupe: SpotColorLoupeState = SpotColorLoupeState(),
    val isSpotColorEncoding: Boolean = false,
    // Sports / Action Mode State (Motion-Freeze & Press-and-Hold Burst)
    val sportsShutterSpeedText: String = "1/1000s",
    val isSportsBurstActive: Boolean = false,
    val sportsBurstCount: Int = 0,
    val sportsBurstMaxFrames: Int = 20
) {
    val effectiveTimerSeconds: Int
        get() = selectedTimer.effectiveSeconds(customTimerSeconds)

    val activeTimerLabel: String
        get() = if (selectedTimer == CaptureTimer.CUSTOM) {
            CaptureTimer.formatDuration(customTimerSeconds)
        } else {
            selectedTimer.displayName
        }

    val nightDurationBadgeText: String
        get() {
            val sec = nightEstimatedDurationSeconds.coerceIn(1.0f, 8.0f)
            val roundedHalf = kotlin.math.round(sec * 2f) / 2f
            return if (kotlin.math.abs(roundedHalf - kotlin.math.round(roundedHalf)) < 0.05f) {
                "~${kotlin.math.round(roundedHalf).toInt()}s"
            } else {
                String.format(java.util.Locale.US, "~%.1fs", roundedHalf)
            }
        }

    val isVideoSessionMode: Boolean
        get() = cameraMode == CameraMode.VIDEO || cameraMode == CameraMode.SLOW_MOTION

    val isDualCaptureMode: Boolean
        get() = cameraMode == CameraMode.DUAL_PHOTO || cameraMode == CameraMode.DUAL_VIDEO

    val isSpotColorMode: Boolean
        get() = cameraMode == CameraMode.SPOT_COLOR_PHOTO || cameraMode == CameraMode.SPOT_COLOR_VIDEO

    val isAnyVideoCaptureMode: Boolean
        get() = isVideoSessionMode ||
            cameraMode == CameraMode.DUAL_VIDEO ||
            cameraMode == CameraMode.SPOT_COLOR_VIDEO

    val timelapseOutputSeconds: Long
        get() = (timelapseFramesCaptured / 30L)

    val timelapseDurationReadout: String
        get() {
            val elMins = timelapseElapsedSeconds / 60L
            val elSecs = timelapseElapsedSeconds % 60L
            val outSec = timelapseOutputSeconds
            val outMins = outSec / 60L
            val outSecs = outSec % 60L
            return String.format(
                java.util.Locale.US,
                "%02d:%02d → %02d:%02d",
                elMins,
                elSecs,
                outMins,
                outSecs
            )
        }

    val isProFocusPeakingOverlayVisible: Boolean
        get() = cameraMode == CameraMode.PRO && isFocusPeakingEnabled

    val isProZebraOverlayVisible: Boolean
        get() = cameraMode == CameraMode.PRO && isZebraStripesEnabled

    val formattedEffectiveMegapixels: String
        get() {
            val mp = effectiveOutputMegapixels.takeIf { it > 0.0 }
                ?: effectiveOutputSize?.takeIf { it.width > 0 && it.height > 0 }?.let {
                    (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                }
                ?: targetCaptureSize?.takeIf { it.width > 0 && it.height > 0 }?.let { raw ->
                    val rect = com.example.util.AspectRatioCropUtil.computeCenterCropRect(
                        width = raw.width,
                        height = raw.height,
                        aspectRatio = aspectRatio,
                        fullScreenAspectRatio = fullScreenAspectRatio
                    )
                    if (rect != null) {
                        (rect.width().toDouble() * rect.height().toDouble()) / 1_000_000.0
                    } else {
                        (raw.width.toDouble() * raw.height.toDouble()) / 1_000_000.0
                    }
                }
                ?: when {
                    photoResolution == PhotoResolution.ULTRA_RES && isUhrSupportedOnCurrentLens && uhrMegapixels > 0.0 -> uhrMegapixels
                    photoResolution == PhotoResolution.STANDARD_8MP -> when (aspectRatio) {
                        CaptureAspectRatio.RATIO_16_9 -> 2.1
                        CaptureAspectRatio.RATIO_FULL -> 1.8
                        else -> 2.4
                    }
                    else -> when (aspectRatio) {
                        CaptureAspectRatio.RATIO_4_3 -> if (photoResolution == PhotoResolution.HIGH_12MP) 9.4 else 12.5
                        CaptureAspectRatio.RATIO_16_9 -> if (photoResolution == PhotoResolution.HIGH_12MP) 8.3 else 9.4
                        CaptureAspectRatio.RATIO_1_1 -> 9.4
                        CaptureAspectRatio.RATIO_FULL -> {
                            val fsRatio = fullScreenAspectRatio.takeIf { it.isFinite() && it > 0f } ?: (9f / 20f)
                            val normalized = if (fsRatio > 1f) 1f / fsRatio else fsRatio
                            val h = (4080.0 * normalized.coerceIn(0.25f, 1f)).coerceAtMost(3072.0)
                            (4080.0 * h) / 1_000_000.0
                        }
                    }
                }
            return if (mp >= 20.0) {
                "${kotlin.math.round(mp).toInt()}MP"
            } else {
                String.format(java.util.Locale.US, "%.1fMP", mp)
            }
        }
}

enum class OemEnhancementMode(val displayName: String, val shortLabel: String, val description: String) {
    AUTOMATIC("Automatic", "AUTO", "Detect and apply verified OEM hardware & ISP enhancements"),
    UNIVERSAL_ONLY("Universal Only", "UNIV", "Strict standard Android Camera2/CameraX implementation")
}

@Immutable
data class DeviceOrientationState(
    val rollAngle: Float = 0f,
    val pitchAngle: Float = 0f,
    val isLevel: Boolean = false
)

@Immutable
data class SettingsUiState(
    val cameraMode: CameraMode = CameraMode.PHOTO,
    val availableResolutionOptions: List<DynamicResolutionOption>,
    val photoResolution: PhotoResolution,
    val isUhrSupportedOnCurrentLens: Boolean,
    val uhrMegapixels: Double,
    val uhrSize: android.util.Size?,
    val standardSensorResolutionText: String,
    val actualConfiguredResolution: android.util.Size?,
    val capturePriority: CapturePriority,
    val isRawSupportedOnCurrentLens: Boolean,
    val rawCaptureMode: RawCaptureMode,
    val isHdrEnabled: Boolean,
    val watermarkConfig: WatermarkConfig,
    val isPostCaptureWatermarkEditingEnabled: Boolean,
    val isWatermarkCacheLimitConfigured: Boolean,
    val watermarkCacheLimit: WatermarkCacheLimit,
    val privateOriginalStorageStats: PrivateOriginalStorageStats,
    val activeOemAdapterName: String,
    val oemEnhancementMode: OemEnhancementMode,
    val supportedVideoQualities: List<VideoQualityOption>,
    val videoQuality: VideoQualityOption,
    val supportedVideoFps: List<VideoFpsOption>,
    val videoFps: VideoFpsOption,
    val isVideoStabilizationSupported: Boolean,
    val isVideoStabilizationEnabled: Boolean,
    val isAudioEnabled: Boolean,
    val supportedVideoCodecs: List<VideoCodecOption> = listOf(VideoCodecOption.H264, VideoCodecOption.HEVC),
    val videoCodec: VideoCodecOption,
    val isSelfieMirrorEnabled: Boolean,
    val isSaveLocationEnabled: Boolean,
    val isKeepScreenAwakeEnabled: Boolean,
    val isHapticFeedbackEnabled: Boolean,
    val volumeKeyAction: VolumeKeyAction,
    val isHistogramEnabled: Boolean,
    val isLevelIndicatorEnabled: Boolean,
    val isShutterSoundEnabled: Boolean,
    val selectedGrid: GridOption,
    val selectedTimer: CaptureTimer,
    val customTimerSeconds: Int = CaptureTimer.DEFAULT_CUSTOM_SECONDS,
    val aspectRatio: CaptureAspectRatio,
    val isStuDOBinEnabled: Boolean = true,
    val binCount: Int = 0
)

fun CameraUiState.toSettingsUiState(): SettingsUiState = SettingsUiState(
    cameraMode = cameraMode,
    availableResolutionOptions = availableResolutionOptions,
    photoResolution = photoResolution,
    isUhrSupportedOnCurrentLens = isUhrSupportedOnCurrentLens,
    uhrMegapixels = uhrMegapixels,
    uhrSize = uhrSize,
    standardSensorResolutionText = standardSensorResolutionText,
    actualConfiguredResolution = actualConfiguredResolution,
    capturePriority = capturePriority,
    isRawSupportedOnCurrentLens = isRawSupportedOnCurrentLens,
    rawCaptureMode = rawCaptureMode,
    isHdrEnabled = isHdrEnabled,
    watermarkConfig = watermarkConfig,
    isPostCaptureWatermarkEditingEnabled = isPostCaptureWatermarkEditingEnabled,
    isWatermarkCacheLimitConfigured = isWatermarkCacheLimitConfigured,
    watermarkCacheLimit = watermarkCacheLimit,
    privateOriginalStorageStats = privateOriginalStorageStats,
    activeOemAdapterName = activeOemAdapterName,
    oemEnhancementMode = oemEnhancementMode,
    supportedVideoQualities = supportedVideoQualities,
    videoQuality = videoQuality,
    supportedVideoFps = supportedVideoFps,
    videoFps = videoFps,
    isVideoStabilizationSupported = isVideoStabilizationSupported,
    isVideoStabilizationEnabled = isVideoStabilizationEnabled,
    isAudioEnabled = isAudioEnabled,
    supportedVideoCodecs = supportedVideoCodecs,
    videoCodec = videoCodec,
    isSelfieMirrorEnabled = isSelfieMirrorEnabled,
    isSaveLocationEnabled = isSaveLocationEnabled,
    isKeepScreenAwakeEnabled = isKeepScreenAwakeEnabled,
    isHapticFeedbackEnabled = isHapticFeedbackEnabled,
    volumeKeyAction = volumeKeyAction,
    isHistogramEnabled = isHistogramEnabled,
    isLevelIndicatorEnabled = isLevelIndicatorEnabled,
    isShutterSoundEnabled = isShutterSoundEnabled,
    selectedGrid = selectedGrid,
    selectedTimer = selectedTimer,
    customTimerSeconds = customTimerSeconds,
    aspectRatio = aspectRatio,
    isStuDOBinEnabled = isStuDOBinEnabled,
    binCount = binCount
)
