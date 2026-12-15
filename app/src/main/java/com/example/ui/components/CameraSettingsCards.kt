package com.example.ui.components

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PrivateOriginalStorageManager
import com.example.model.CaptureAspectRatio
import com.example.model.CapturePriority
import com.example.model.CaptureTimer
import com.example.model.DynamicResolutionOption
import com.example.model.GridOption
import com.example.model.OemEnhancementMode
import com.example.model.PhotoResolution
import com.example.model.PrivateOriginalStorageStats
import com.example.model.RawCaptureMode
import com.example.model.SettingsUiState
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.model.VolumeKeyAction
import com.example.model.WatermarkCacheLimit
import com.example.model.WatermarkConfig
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SettingsCategoryHeaderStyle
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDOBlack
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import com.example.util.CameraMetadataUtil
import com.example.util.WatermarkPainter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

// Pre-allocated Liquid Glass constants (dark frosted glass 0.58 alpha + 1dp specular border 0.28 -> 0.06)
private val StudioButtonShape = RoundedCornerShape(14.dp)
private val PreviewInnerShape = RoundedCornerShape(10.dp)
private val CardCornerDp = 22.dp

private val CardBackgroundFill = LiquidGlassSurfaceFill // rgba(28, 28, 32, 0.58)
private val CardBorderTopColor = Color.White.copy(alpha = 0.28f)
private val CardBorderMidColor = Color.White.copy(alpha = 0.14f)
private val CardBorderBottomColor = Color.White.copy(alpha = 0.06f)
private val DividerColor = Color.White.copy(alpha = 0.08f)
private val SwitchUncheckedTrackColor = Color.White.copy(alpha = 0.14f)
private val PreviewContainerBg = Color.Black.copy(alpha = 0.48f)
private val PreviewPlaceholderBg = Color(0xFF14151C)

// Pre-allocated immutable TextStyles (Plus Jakarta Sans for labels/headers, JetBrains Mono for technical specs)
private val CardTitleStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = StuDOWhite,
    fontSize = 14.sp,
    fontWeight = FontWeight.SemiBold
)
private val CardCompactSubtitleStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = StuDOSilverMuted,
    fontSize = 11.sp
)
private val MonoBadgeStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    color = ChampagneGold,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold
)
private val MonoReadoutStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    color = StuDOSilver,
    fontSize = 11.sp,
    fontWeight = FontWeight.Medium
)
private val PreviewHeaderTitleStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = ChampagneGold,
    fontSize = 10.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 1.2.sp
)
private val PreviewStyleNameStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = StuDOSilver,
    fontSize = 10.sp,
    fontWeight = FontWeight.Medium
)
private val PreviewLoadingStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = StuDOSilverMuted,
    fontSize = 11.sp
)
private val ButtonLabelStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = Color.Black,
    fontSize = 13.sp,
    fontWeight = FontWeight.Bold
)
private val AboutTitleStyle = TextStyle(
    fontFamily = PlusJakartaSansFontFamily,
    color = StuDOWhite,
    fontSize = 14.sp,
    fontWeight = FontWeight.SemiBold
)
private val AboutVersionStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    color = ChampagneGold,
    fontSize = 12.sp,
    fontWeight = FontWeight.Bold
)

// Cached enum lists to avoid Enum.entries allocations during fast scrolling
internal val ALL_PHOTO_RESOLUTIONS: List<PhotoResolution> = PhotoResolution.entries.toList()
internal val NON_UHR_PHOTO_RESOLUTIONS: List<PhotoResolution> =
    PhotoResolution.entries.filter { it != PhotoResolution.ULTRA_RES }
internal val CAPTURE_PRIORITIES: List<CapturePriority> = CapturePriority.entries.toList()
private val RAW_CAPTURE_MODES: List<RawCaptureMode> = RawCaptureMode.entries.toList()
private val OEM_ENHANCEMENT_MODES: List<OemEnhancementMode> = OemEnhancementMode.entries.toList()
private val DEFAULT_VIDEO_QUALITIES: List<VideoQualityOption> =
    listOf(VideoQualityOption.QUALITY_1080P, VideoQualityOption.QUALITY_720P)
private val DEFAULT_VIDEO_FPS: List<VideoFpsOption> =
    listOf(VideoFpsOption.FPS_AUTO, VideoFpsOption.FPS_24, VideoFpsOption.FPS_30)
private val VOLUME_KEY_ACTIONS: List<VolumeKeyAction> = VolumeKeyAction.entries.toList()
private val GRID_OPTIONS: List<GridOption> = GridOption.entries.toList()
private val CAPTURE_TIMERS: List<CaptureTimer> = CaptureTimer.entries.toList()
private val ASPECT_RATIO_OPTIONS: List<CaptureAspectRatio> = listOf(
    CaptureAspectRatio.RATIO_4_3,
    CaptureAspectRatio.RATIO_16_9,
    CaptureAspectRatio.RATIO_1_1,
    CaptureAspectRatio.RATIO_FULL
)
private val WATERMARK_CACHE_LIMITS: List<WatermarkCacheLimit> = WatermarkCacheLimit.entries.toList()

private const val PREVIEW_RENDER_WIDTH = 360
private const val PREVIEW_RENDER_HEIGHT = 225

enum class CardGroupPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM
}

internal val LocalSettingsSwitchColors = staticCompositionLocalOf<SwitchColors?> { null }

/**
 * Technical metadata topics displayed in the floating Liquid Glass `(i)` info tooltip/sheet.
 */
enum class SettingsInfoTopic(
    val title: String,
    val badge: String,
    val glyph: StuDOSettingGlyph,
    val explanation: String
) {
    PHOTO_RESOLUTION(
        title = "Photo Resolution",
        badge = "SENSOR OUTPUT",
        glyph = StuDOSettingGlyph.PHOTO_RESOLUTION,
        explanation = "Controls JPEG sensor output dimensions and pixel binning. Full 12.5MP preserves native quad-bayer detail, High 9.4MP balances framing and throughput, Standard 2.4MP minimizes storage footprint, and Ultra High Resolution unlocks unbinned hardware mode when supported."
    ),
    FILE_FORMAT(
        title = "File Format",
        badge = "RAW_SENSOR DNG",
        glyph = StuDOSettingGlyph.FILE_FORMAT,
        explanation = "Choose between processed JPEG, dual JPEG+RAW (saving an uncompressed 10/12-bit DNG alongside your JPEG), or RAW Only for maximum post-processing latitude in highlight recovery and white balance."
    ),
    HDR(
        title = "HDR (High Dynamic Range)",
        badge = "MULTI-EXPOSURE",
        glyph = StuDOSettingGlyph.HDR,
        explanation = "Synthesizes bracketed short and long exposures to protect bright sky highlights while lifting shadow detail in high-contrast scenes."
    ),
    WATERMARK(
        title = "Watermark & Studio",
        badge = "EXIF STAMPING",
        glyph = StuDOSettingGlyph.WATERMARK,
        explanation = "Renders studio borders, lens focal metadata, and custom signatures onto captured photos. Turning on Post-Capture Editing also caches a clean private original so watermarks can be edited or removed non-destructively later."
    ),
    VIDEO_RESOLUTION(
        title = "Video Resolution",
        badge = "RECORDING STREAM",
        glyph = StuDOSettingGlyph.VIDEO_RESOLUTION,
        explanation = "Sets the hardware encoder output resolution (4K, 1080p, 720p, or 480p) supported by the active rear or front camera sensor."
    ),
    TARGET_FRAMERATE(
        title = "Target Framerate",
        badge = "AE CADENCE",
        glyph = StuDOSettingGlyph.FRAMERATE,
        explanation = "Locks the camera auto-exposure frame cadence. Auto adapts dynamically for low light, 24 FPS delivers classic cinema motion blur, and 30/60 FPS maximize temporal smoothness."
    ),
    EIS(
        title = "Electronic Video Stabilization",
        badge = "GYRO EIS",
        glyph = StuDOSettingGlyph.EIS_STABILIZATION,
        explanation = "Uses real-time gyroscope telemetry and sensor margin cropping to counter handheld jitter and walking motion vibrations during video capture."
    ),
    RECORD_AUDIO(
        title = "Record Audio",
        badge = "AAC TRACK",
        glyph = StuDOSettingGlyph.RECORD_AUDIO,
        explanation = "Captures synchronized stereo/mono microphone audio alongside your video stream. Requires Microphone permission."
    ),
    FRAMING_GRID(
        title = "Framing Grid",
        badge = "COMPOSITION",
        glyph = StuDOSettingGlyph.FRAMING_GRID,
        explanation = "Overlays live composition guides (Rule of Thirds, 4×4, Diagonals, Golden Ratio Phi, Fibonacci Spiral, 1:1 Square, Crosshair, or 2.39:1 Cinema) directly on the viewfinder without appearing in saved photos."
    ),
    ASPECT_RATIO(
        title = "Aspect Ratio",
        badge = "SENSOR CROP",
        glyph = StuDOSettingGlyph.ASPECT_RATIO,
        explanation = "Selects the live framing and still output aspect ratio. 4:3 uses the full native sensor height; 16:9, 1:1, and FULL frame cleanly inside Liquid Glass edges."
    ),
    CAPTURE_TIMER(
        title = "Capture Timer",
        badge = "SELF-TIMER",
        glyph = StuDOSettingGlyph.CAPTURE_TIMER,
        explanation = "Adds a countdown delay (Off, 3s, 5s, 10s, or a custom duration from 1s to 5m) before triggering the shutter."
    ),
    HORIZON_LEVEL(
        title = "Horizon Level Indicator",
        badge = "IMU LEVEL",
        glyph = StuDOSettingGlyph.HORIZON_LEVEL,
        explanation = "Uses device orientation sensors to display an optical pitch and roll reticle so architectural lines and horizons stay dead level."
    ),
    STUDO_BIN(
        title = "StuDO Bin",
        badge = "RECOVERY / DELETE",
        glyph = StuDOSettingGlyph.RECYCLE_BIN,
        explanation = "When ON, deleted photos and videos are safely stored in StuDO Bin for recovery. When turned OFF, deleted items are permanently deleted immediately from storage."
    ),
    SELFIE_MIRROR(
        title = "Mirror Front Camera Selfies",
        badge = "ORIENTATION",
        glyph = StuDOSettingGlyph.SELFIE_MIRROR,
        explanation = "Saves front-facing photos horizontally mirrored so the final image matches what you saw in the selfie preview."
    ),
    VOLUME_BUTTONS(
        title = "Volume Buttons Function",
        badge = "HARDWARE KEY",
        glyph = StuDOSettingGlyph.VOLUME_BUTTONS,
        explanation = "Maps the physical volume rocker keys when the viewfinder is active: trigger Shutter/Record, step optical Zoom, or adjust System Volume."
    ),
    SHUTTER_SOUND(
        title = "Shutter Click Sound",
        badge = "AUDIO FEEDBACK",
        glyph = StuDOSettingGlyph.SHUTTER_SOUND,
        explanation = "Plays a crisp acoustic shutter cue when capturing still photos or starting/stopping video."
    ),
    CAPTURE_PRIORITY(
        title = "Capture Priority",
        badge = "ISP PIPELINE",
        glyph = StuDOSettingGlyph.CAPTURE_PRIORITY,
        explanation = "Standard (Default): Instant zero-delay shutter capture at full resolution (4080 × 3072)—best for everyday moments, fast action, and rapid consecutive shots.\n\nHi-Res Detail: Combines multiple frames for cleaner shadows, reduced noise, and richer dynamic range—ideal for landscapes, indoor lighting, and still subjects."
    ),
    PROCESSING_ENGINE(
        title = "Camera Processing Engine",
        badge = "HAL / OEM ADAPTER",
        glyph = StuDOSettingGlyph.PROCESSING_ENGINE,
        explanation = "Automatic enables verified OEM vendor extensions and ISP optimizations for your device; Universal Only enforces strict standard Android Camera2/CameraX behavior."
    ),
    HEVC_CODEC(
        title = "High Efficiency Video (HEVC)",
        badge = "H.265 ENCODER",
        glyph = StuDOSettingGlyph.HEVC_CODEC,
        explanation = "Encodes video with H.265/HEVC instead of H.264/AVC to cut file sizes substantially while preserving crisp detail."
    ),
    RGB_HISTOGRAM(
        title = "Live RGB Histogram",
        badge = "EXPOSURE METER",
        glyph = StuDOSettingGlyph.RGB_HISTOGRAM,
        explanation = "Renders a draggable real-time luminance and RGB channel exposure graph on the viewfinder with highlight/shadow clipping indicators."
    ),
    SAVE_LOCATION(
        title = "Save Location (Geotagging)",
        badge = "EXIF GPS",
        glyph = StuDOSettingGlyph.SAVE_LOCATION,
        explanation = "Embeds device GPS latitude and longitude coordinates into photo and video EXIF metadata tags."
    ),
    KEEP_AWAKE(
        title = "Keep Screen Awake",
        badge = "DISPLAY LOCK",
        glyph = StuDOSettingGlyph.KEEP_AWAKE,
        explanation = "Prevents the screen from dimming or sleeping while the live viewfinder is open during tripod or long-exposure setups."
    ),
    HAPTICS(
        title = "Haptic Feedback",
        badge = "TACTILE ENGINE",
        glyph = StuDOSettingGlyph.HAPTICS,
        explanation = "Delivers crisp CLOCK_TICK tactile vibrations across Liquid Glass segmented selectors, dials, focus lock, and shutter triggers."
    ),
    ABOUT_HARDWARE(
        title = "About & Hardware Info",
        badge = "DIAGNOSTICS",
        glyph = StuDOSettingGlyph.ADVANCED_TUNING,
        explanation = "Displays active build version. Tap the version badge 5 times to open the full Camera2 HAL, sensor, lens, and encoder hardware diagnostics report."
    )
}

/**
 * Thread-safe LRU cache with in-flight deduplication for pre-converted Compose ImageBitmaps
 * of live watermark previews.
 */
object WatermarkPreviewCache {
    private const val MAX_ENTRIES = 6
    private val cache = LruCache<WatermarkConfig, ImageBitmap>(MAX_ENTRIES)
    private val inFlight = mutableMapOf<WatermarkConfig, CompletableDeferred<ImageBitmap?>>()

    @Synchronized
    fun get(config: WatermarkConfig): ImageBitmap? = cache.get(config)

    @Synchronized
    fun put(config: WatermarkConfig, imageBitmap: ImageBitmap) {
        cache.put(config, imageBitmap)
    }

    @Synchronized
    fun clear() {
        cache.evictAll()
        inFlight.clear()
    }

    suspend fun getOrRender(context: Context, config: WatermarkConfig): ImageBitmap? {
        get(config)?.let { return it }

        var isOwner = false
        val deferred = synchronized(inFlight) {
            get(config)?.let { return it }
            inFlight[config] ?: CompletableDeferred<ImageBitmap?>().also {
                inFlight[config] = it
                isOwner = true
            }
        }

        if (!isOwner) {
            return deferred.await()
        }

        val appContext = context.applicationContext
        return try {
            val renderedBitmap = withContext(Dispatchers.Default) {
                ensureActive()
                get(config)?.let { return@withContext it }

                val base = WatermarkPainter.getReadOnlySamplePhoto(PREVIEW_RENDER_WIDTH, PREVIEW_RENDER_HEIGHT)
                val meta = CameraMetadataUtil.samplePreviewMetadata(PREVIEW_RENDER_WIDTH, PREVIEW_RENDER_HEIGHT)
                val rendered = WatermarkPainter.applyWatermark(
                    source = base,
                    config = config,
                    metadata = meta,
                    context = appContext
                )
                ensureActive()
                rendered.prepareToDraw()
                val imageBitmap = rendered.asImageBitmap()
                put(config, imageBitmap)
                imageBitmap
            }
            deferred.complete(renderedBitmap)
            renderedBitmap
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            synchronized(inFlight) {
                if (inFlight[config] === deferred) {
                    inFlight.remove(config)
                }
            }
        }
    }
}

/**
 * Fast, scroll-safe Liquid Glass card surface (22dp corners, rgba(28,28,32,0.58) dark glass,
 * 1dp top-to-bottom specular border 0.28 -> 0.06, zero live shader overhead).
 */
private fun Modifier.liquidSettingsCardSurface(
    cornerDp: Dp = CardCornerDp,
    fillColor: Color = CardBackgroundFill
): Modifier = this.drawWithCache {
    val radiusPx = cornerDp.toPx()
    val cr = CornerRadius(radiusPx, radiusPx)
    val strokePx = 1.dp.toPx()
    val halfStroke = strokePx * 0.5f
    val borderStroke = Stroke(width = strokePx)
    val strokeTopLeft = Offset(halfStroke, halfStroke)
    val strokeSize = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f)
    )
    val specularBorder = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to CardBorderTopColor,
            0.50f to CardBorderMidColor,
            1.0f to CardBorderBottomColor
        ),
        startY = 0f,
        endY = size.height
    )
    onDrawBehind {
        drawRoundRect(color = fillColor, cornerRadius = cr)
        if (strokeSize.width > 0f && strokeSize.height > 0f) {
            drawRoundRect(
                brush = specularBorder,
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = cr,
                style = borderStroke
            )
        }
    }
}

private fun Modifier.settingsRoundedSurface(
    cornerDp: Dp,
    fillColor: Color,
    borderColor: Color? = null,
    borderWidthDp: Dp = 1.dp
): Modifier = this.drawWithCache {
    val radiusPx = cornerDp.toPx()
    val cornerRadius = CornerRadius(radiusPx, radiusPx)
    val strokePx = if (borderColor != null) borderWidthDp.toPx() else 0f
    val halfStroke = strokePx * 0.5f
    val strokeStyle = if (borderColor != null) Stroke(width = strokePx) else null
    val strokeTopLeft = Offset(halfStroke, halfStroke)
    val strokeSize = Size(
        (size.width - strokePx).coerceAtLeast(0f),
        (size.height - strokePx).coerceAtLeast(0f)
    )
    onDrawBehind {
        drawRoundRect(
            color = fillColor,
            cornerRadius = cornerRadius
        )
        if (borderColor != null && strokeStyle != null && strokeSize.width > 0f && strokeSize.height > 0f) {
            drawRoundRect(
                color = borderColor,
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = cornerRadius,
                style = strokeStyle
            )
        }
    }
}

@Composable
fun SettingsSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title.uppercase(Locale.US),
        style = SettingsCategoryHeaderStyle,
        modifier = modifier.padding(top = 12.dp, bottom = 8.dp, start = 4.dp)
    )
}

@Composable
fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .liquidSettingsCardSurface()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

@Composable
private fun SettingsGroupedSurface(
    groupPosition: CardGroupPosition,
    topContentPaddingDp: Int,
    bottomContentPaddingDp: Int,
    drawBottomDivider: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val outerModifier = if (groupPosition == CardGroupPosition.SINGLE || groupPosition == CardGroupPosition.BOTTOM) {
        modifier.fillMaxWidth().padding(bottom = 10.dp)
    } else {
        modifier.fillMaxWidth()
    }

    val drawModifier = when (groupPosition) {
        CardGroupPosition.SINGLE -> Modifier.liquidSettingsCardSurface()
        CardGroupPosition.MIDDLE -> Modifier.drawWithCache {
            val strokePx = 1.dp.toPx()
            val halfStroke = strokePx * 0.5f
            val dividerInsetPx = 16.dp.toPx()
            val dividerStrokePx = 0.6.dp.toPx()
            onDrawBehind {
                drawRect(color = CardBackgroundFill)
                drawLine(
                    color = CardBorderMidColor,
                    start = Offset(halfStroke, 0f),
                    end = Offset(halfStroke, size.height),
                    strokeWidth = strokePx
                )
                drawLine(
                    color = CardBorderMidColor,
                    start = Offset(size.width - halfStroke, 0f),
                    end = Offset(size.width - halfStroke, size.height),
                    strokeWidth = strokePx
                )
                if (drawBottomDivider && size.width > dividerInsetPx * 2f) {
                    val dividerY = size.height - dividerStrokePx * 0.5f
                    drawLine(
                        color = DividerColor,
                        start = Offset(dividerInsetPx, dividerY),
                        end = Offset(size.width - dividerInsetPx, dividerY),
                        strokeWidth = dividerStrokePx
                    )
                }
            }
        }
        CardGroupPosition.TOP -> Modifier.drawWithCache {
            val strokePx = 1.dp.toPx()
            val halfStroke = strokePx * 0.5f
            val radiusPx = CardCornerDp.toPx().coerceAtMost(size.width * 0.5f).coerceAtMost(size.height)
            val corner = CornerRadius(radiusPx, radiusPx)
            val dividerInsetPx = 16.dp.toPx()
            val dividerStrokePx = 0.6.dp.toPx()
            val borderStroke = Stroke(width = strokePx)
            val fillPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = size.width,
                        bottom = size.height,
                        topLeftCornerRadius = corner,
                        topRightCornerRadius = corner
                    )
                )
            }
            val borderPath = if (size.width > strokePx && size.height > radiusPx && radiusPx > halfStroke) {
                Path().apply {
                    moveTo(halfStroke, size.height)
                    lineTo(halfStroke, radiusPx)
                    arcTo(
                        rect = Rect(halfStroke, halfStroke, radiusPx * 2f - halfStroke, radiusPx * 2f - halfStroke),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(size.width - radiusPx, halfStroke)
                    arcTo(
                        rect = Rect(
                            size.width - radiusPx * 2f + halfStroke,
                            halfStroke,
                            size.width - halfStroke,
                            radiusPx * 2f - halfStroke
                        ),
                        startAngleDegrees = 270f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(size.width - halfStroke, size.height)
                }
            } else {
                null
            }
            val topBorderBrush = Brush.verticalGradient(
                colors = listOf(CardBorderTopColor, CardBorderMidColor),
                startY = 0f,
                endY = size.height
            )
            onDrawBehind {
                drawPath(path = fillPath, color = CardBackgroundFill)
                if (borderPath != null) {
                    drawPath(path = borderPath, brush = topBorderBrush, style = borderStroke)
                }
                if (drawBottomDivider && size.width > dividerInsetPx * 2f) {
                    val dividerY = size.height - dividerStrokePx * 0.5f
                    drawLine(
                        color = DividerColor,
                        start = Offset(dividerInsetPx, dividerY),
                        end = Offset(size.width - dividerInsetPx, dividerY),
                        strokeWidth = dividerStrokePx
                    )
                }
            }
        }
        CardGroupPosition.BOTTOM -> Modifier.drawWithCache {
            val strokePx = 1.dp.toPx()
            val halfStroke = strokePx * 0.5f
            val radiusPx = CardCornerDp.toPx().coerceAtMost(size.width * 0.5f).coerceAtMost(size.height)
            val corner = CornerRadius(radiusPx, radiusPx)
            val dividerInsetPx = 16.dp.toPx()
            val dividerStrokePx = 0.6.dp.toPx()
            val borderStroke = Stroke(width = strokePx)
            val fillPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = size.width,
                        bottom = size.height,
                        bottomLeftCornerRadius = corner,
                        bottomRightCornerRadius = corner
                    )
                )
            }
            val borderPath = if (size.width > strokePx && size.height > radiusPx && radiusPx > halfStroke) {
                Path().apply {
                    moveTo(halfStroke, 0f)
                    lineTo(halfStroke, size.height - radiusPx)
                    arcTo(
                        rect = Rect(
                            halfStroke,
                            size.height - radiusPx * 2f + halfStroke,
                            radiusPx * 2f - halfStroke,
                            size.height - halfStroke
                        ),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = -90f,
                        forceMoveTo = false
                    )
                    lineTo(size.width - radiusPx, size.height - halfStroke)
                    arcTo(
                        rect = Rect(
                            size.width - radiusPx * 2f + halfStroke,
                            size.height - radiusPx * 2f + halfStroke,
                            size.width - halfStroke,
                            size.height - halfStroke
                        ),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = -90f,
                        forceMoveTo = false
                    )
                    lineTo(size.width - halfStroke, 0f)
                }
            } else {
                null
            }
            val bottomBorderBrush = Brush.verticalGradient(
                colors = listOf(CardBorderMidColor, CardBorderBottomColor),
                startY = 0f,
                endY = size.height
            )
            onDrawBehind {
                drawPath(path = fillPath, color = CardBackgroundFill)
                if (borderPath != null) {
                    drawPath(path = borderPath, brush = bottomBorderBrush, style = borderStroke)
                }
                if (drawBottomDivider && size.width > dividerInsetPx * 2f) {
                    val dividerY = size.height - dividerStrokePx * 0.5f
                    drawLine(
                        color = DividerColor,
                        start = Offset(dividerInsetPx, dividerY),
                        end = Offset(size.width - dividerInsetPx, dividerY),
                        strokeWidth = dividerStrokePx
                    )
                }
            }
        }
    }

    Box(
        modifier = outerModifier
            .then(drawModifier)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = topContentPaddingDp.dp,
                bottom = bottomContentPaddingDp.dp
            )
    ) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsTitleWithInfoHeader(
    glyph: StuDOSettingGlyph,
    title: String,
    topic: SettingsInfoTopic,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    tint: Color = StuDOSilver,
    trailingBadge: (@Composable () -> Unit)? = null
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        haptic.contextClick()
                        onShowInfo(topic)
                    }
                )
                .padding(vertical = 2.dp)
                .testTag("settings_title_${topic.name.lowercase()}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StuDOGlyphIcon(
                glyph = glyph,
                tint = tint,
                size = 18.dp,
                contentDescription = title
            )
            Text(
                text = title,
                style = CardTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        if (trailingBadge != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingBadge()
        }
    }
}

@Composable
private fun rememberSettingsSwitchColors(): SwitchColors {
    LocalSettingsSwitchColors.current?.let { return it }
    return SwitchDefaults.colors(
        checkedThumbColor = StuDOBlack,
        checkedTrackColor = ChampagneGold,
        uncheckedThumbColor = StuDOSilver,
        uncheckedTrackColor = SwitchUncheckedTrackColor,
        uncheckedBorderColor = Color.White.copy(alpha = 0.20f)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsSwitchRow(
    glyph: StuDOSettingGlyph,
    title: String,
    infoTopic: SettingsInfoTopic,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    titleTestTag: String = "settings_title_${infoTopic.name.lowercase()}"
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = {
                        haptic.contextClick()
                        onShowInfo(infoTopic)
                    }
                )
                .padding(vertical = 4.dp)
                .testTag(titleTestTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StuDOGlyphIcon(
                glyph = glyph,
                tint = if (isChecked) ChampagneGold else StuDOSilver,
                size = 18.dp,
                contentDescription = title
            )
            Text(
                text = title,
                style = CardTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Switch(
            checked = isChecked,
            onCheckedChange = { checked ->
                haptic.tick()
                onCheckedChange(checked)
            },
            colors = rememberSettingsSwitchColors(),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
fun GroupedSwitchItem(
    glyph: StuDOSettingGlyph,
    title: String,
    infoTopic: SettingsInfoTopic,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    groupPosition: CardGroupPosition,
    modifier: Modifier = Modifier
) {
    val topPad = if (groupPosition == CardGroupPosition.TOP || groupPosition == CardGroupPosition.SINGLE) 10 else 4
    val bottomPad = if (groupPosition == CardGroupPosition.BOTTOM || groupPosition == CardGroupPosition.SINGLE) 10 else 4
    val showDivider = groupPosition == CardGroupPosition.TOP || groupPosition == CardGroupPosition.MIDDLE

    SettingsGroupedSurface(
        groupPosition = groupPosition,
        topContentPaddingDp = topPad,
        bottomContentPaddingDp = bottomPad,
        drawBottomDivider = showDivider,
        modifier = modifier
    ) {
        SettingsSwitchRow(
            glyph = glyph,
            title = title,
            infoTopic = infoTopic,
            onShowInfo = onShowInfo,
            isChecked = isChecked,
            onCheckedChange = onCheckedChange,
            testTag = testTag
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupedInfoItem(
    glyph: StuDOSettingGlyph,
    title: String,
    badgeText: String,
    infoTopic: SettingsInfoTopic,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    testTag: String,
    groupPosition: CardGroupPosition,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val topPad = if (groupPosition == CardGroupPosition.TOP || groupPosition == CardGroupPosition.SINGLE) 10 else 4
    val bottomPad = if (groupPosition == CardGroupPosition.BOTTOM || groupPosition == CardGroupPosition.SINGLE) 10 else 4
    val showDivider = groupPosition == CardGroupPosition.TOP || groupPosition == CardGroupPosition.MIDDLE

    SettingsGroupedSurface(
        groupPosition = groupPosition,
        topContentPaddingDp = topPad,
        bottomContentPaddingDp = bottomPad,
        drawBottomDivider = showDivider,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .testTag(testTag),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = {
                            haptic.contextClick()
                            onShowInfo(infoTopic)
                        }
                    )
                    .padding(vertical = 4.dp)
                    .testTag("settings_title_${infoTopic.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StuDOGlyphIcon(
                    glyph = glyph,
                    tint = StuDOSilver,
                    size = 18.dp,
                    contentDescription = title
                )
                Text(
                    text = title,
                    style = CardTitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .settingsRoundedSurface(
                        cornerDp = 10.dp,
                        fillColor = Color.White.copy(alpha = 0.08f),
                        borderColor = Color.White.copy(alpha = 0.18f),
                        borderWidthDp = 0.8.dp
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MonoReadoutStyle
                )
            }
        }
    }
}

private fun formatMegapixelCompact(mp: Double): String {
    if (mp <= 0.0) return ""
    return String.format(Locale.US, "%.1fMP", mp)
}

private fun compactResolutionPillLabel(
    resolution: PhotoResolution,
    dynamicOption: DynamicResolutionOption?,
    uhrMegapixels: Double,
    hasFourTiers: Boolean
): String {
    val mpFromOption = dynamicOption?.megapixels ?: when (resolution) {
        PhotoResolution.ULTRA_RES -> if (uhrMegapixels > 0.0) uhrMegapixels else 50.0
        PhotoResolution.MAX -> 12.5
        PhotoResolution.HIGH_12MP -> 9.4
        PhotoResolution.STANDARD_8MP -> 2.4
    }
    val mpText = if (resolution == PhotoResolution.ULTRA_RES && mpFromOption >= 20.0) {
        "${mpFromOption.roundToInt()}MP"
    } else {
        formatMegapixelCompact(mpFromOption)
    }

    return when (resolution) {
        PhotoResolution.ULTRA_RES -> if (hasFourTiers) "$mpText UHR" else "Ultra $mpText"
        PhotoResolution.MAX -> "Full $mpText"
        PhotoResolution.HIGH_12MP -> "High $mpText"
        PhotoResolution.STANDARD_8MP -> if (hasFourTiers) "Std $mpText" else "Standard $mpText"
    }
}

@Composable
fun PhotoResolutionCompactCard(
    availableOptions: List<DynamicResolutionOption>,
    selectedResolution: PhotoResolution,
    isUhrSupported: Boolean,
    uhrMegapixels: Double,
    onSelectResolution: (PhotoResolution) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = remember(availableOptions, isUhrSupported) {
        if (availableOptions.isNotEmpty()) {
            availableOptions.map { it.resolution }
        } else if (isUhrSupported) {
            ALL_PHOTO_RESOLUTIONS
        } else {
            NON_UHR_PHOTO_RESOLUTIONS
        }
    }
    val optionMap = remember(availableOptions) {
        availableOptions.associateBy { it.resolution }
    }
    val hasFourTiers = options.size >= 4
    val activeDimText = optionMap[selectedResolution]?.dimensionsText

    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.PHOTO_RESOLUTION,
            title = "Photo Resolution",
            topic = SettingsInfoTopic.PHOTO_RESOLUTION,
            onShowInfo = onShowInfo,
            trailingBadge = activeDimText?.let { dims ->
                {
                    Text(
                        text = dims,
                        style = MonoBadgeStyle
                    )
                }
            }
        )

        SlidingLiquidPillSelector(
            options = options,
            selectedOption = selectedResolution.takeIf { it in options } ?: options.first(),
            labelProvider = { res ->
                compactResolutionPillLabel(
                    resolution = res,
                    dynamicOption = optionMap[res],
                    uhrMegapixels = uhrMegapixels,
                    hasFourTiers = hasFourTiers
                )
            },
            onSelect = onSelectResolution,
            useMonospace = true,
            fontSize = if (hasFourTiers) 9.5.sp else 10.5.sp,
            itemTagProvider = { "settings_resolution_option_${it.name.lowercase()}" }
        )
    }
}

@Composable
fun RawCaptureCard(
    rawCaptureMode: RawCaptureMode,
    onSelectRawMode: (RawCaptureMode) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.FILE_FORMAT,
            title = "File Format",
            topic = SettingsInfoTopic.FILE_FORMAT,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = RAW_CAPTURE_MODES,
            selectedOption = rawCaptureMode,
            labelProvider = { mode ->
                when (mode) {
                    RawCaptureMode.OFF -> "JPEG"
                    RawCaptureMode.JPEG_AND_DNG -> "JPEG+RAW"
                    RawCaptureMode.DNG_ONLY -> "RAW"
                }
            },
            onSelect = onSelectRawMode,
            useMonospace = true,
            fontSize = 11.sp,
            itemTagProvider = { "settings_raw_option_${it.name.lowercase()}" }
        )
    }
}

@Composable
fun HdrSwitchCard(
    isHdrEnabled: Boolean,
    onToggleHdr: () -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val onCheckedChange = remember(onToggleHdr) { { _: Boolean -> onToggleHdr() } }
    SettingsCard(modifier = modifier) {
        SettingsSwitchRow(
            glyph = StuDOSettingGlyph.HDR,
            title = "HDR",
            infoTopic = SettingsInfoTopic.HDR,
            onShowInfo = onShowInfo,
            isChecked = isHdrEnabled,
            onCheckedChange = onCheckedChange,
            testTag = "settings_toggle_hdr"
        )
    }
}

@Composable
fun WatermarkCard(
    watermarkConfig: WatermarkConfig,
    isPostCaptureWatermarkEditingEnabled: Boolean = false,
    isWatermarkCacheLimitConfigured: Boolean = false,
    watermarkCacheLimit: WatermarkCacheLimit = WatermarkCacheLimit.GB_1,
    storageStats: PrivateOriginalStorageStats = PrivateOriginalStorageStats(),
    onToggleWatermark: () -> Unit,
    onOpenWatermarkStudio: () -> Unit,
    onSetPostCaptureWatermarkEditing: (Boolean, WatermarkCacheLimit?) -> Unit = { _, _ -> },
    onSetWatermarkCacheLimit: (WatermarkCacheLimit) -> Unit = {},
    onClearAllPrivateOriginals: () -> Unit = {},
    onShowInfo: (SettingsInfoTopic) -> Unit = {},
    isScrollInProgress: () -> Boolean = { false },
    modifier: Modifier = Modifier
) {
    var showFirstTimeSetupDialog by remember { mutableStateOf(false) }
    var showStorageManagementDialog by remember { mutableStateOf(false) }

    val onCheckedChange = remember(onToggleWatermark) { { _: Boolean -> onToggleWatermark() } }
    val onPostCaptureCheckedChange = remember(
        isPostCaptureWatermarkEditingEnabled,
        isWatermarkCacheLimitConfigured,
        onSetPostCaptureWatermarkEditing
    ) {
        { wantEnable: Boolean ->
            if (wantEnable && !isWatermarkCacheLimitConfigured) {
                showFirstTimeSetupDialog = true
            } else {
                onSetPostCaptureWatermarkEditing(wantEnable, null)
            }
        }
    }

    SettingsCard(modifier = modifier.animateContentSize(spring(dampingRatio = 0.82f, stiffness = 380f))) {
        SettingsSwitchRow(
            glyph = StuDOSettingGlyph.WATERMARK,
            title = "Watermark",
            infoTopic = SettingsInfoTopic.WATERMARK,
            onShowInfo = onShowInfo,
            isChecked = watermarkConfig.isEnabled,
            onCheckedChange = onCheckedChange,
            testTag = "settings_toggle_watermark"
        )

        AnimatedVisibility(
            visible = watermarkConfig.isEnabled,
            enter = expandVertically(tween(200)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(6.dp))

                LiveWatermarkPreviewCard(
                    watermarkConfig = watermarkConfig,
                    isScrollInProgress = isScrollInProgress
                )

                Spacer(modifier = Modifier.height(8.dp))

                val hapticsEnabled = LocalStuDOHapticsEnabled.current
                val haptic = rememberStuDOHaptic(hapticsEnabled)
                Button(
                    onClick = {
                        haptic.tick()
                        onOpenWatermarkStudio()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold),
                    shape = StudioButtonShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("open_watermark_studio_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Customize in Watermark Studio",
                        style = ButtonLabelStyle
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = DividerColor, thickness = 0.8.dp)
                Spacer(modifier = Modifier.height(6.dp))

                SettingsSwitchRow(
                    glyph = StuDOSettingGlyph.WATERMARK,
                    title = "Post-Capture Watermark Editing",
                    infoTopic = SettingsInfoTopic.WATERMARK,
                    onShowInfo = onShowInfo,
                    isChecked = isPostCaptureWatermarkEditingEnabled,
                    onCheckedChange = onPostCaptureCheckedChange,
                    testTag = "settings_toggle_post_capture_watermark",
                    titleTestTag = "settings_title_post_capture_watermark"
                )

                Spacer(modifier = Modifier.height(6.dp))

                val usedText = PrivateOriginalStorageManager.formatStorageSize(storageStats.usedBytes)
                val maxText = PrivateOriginalStorageManager.formatStorageSize(watermarkCacheLimit.limitBytes)
                val countLabel = if (storageStats.originalCount == 1) "1 original" else "${storageStats.originalCount} originals"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = false,
                            accentColor = ChampagneGold
                        )
                        .liquidTactileClickable { showStorageManagementDialog = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("open_watermark_storage_button"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StuDOGlyphIcon(
                            glyph = StuDOSettingGlyph.RECYCLE_BIN,
                            tint = if (isPostCaptureWatermarkEditingEnabled) ChampagneGold else StuDOSilver,
                            size = 18.dp,
                            contentDescription = "Private Original Cache Storage"
                        )
                        Column {
                            Text(
                                text = "Private Originals Storage",
                                style = CardTitleStyle
                            )
                            Text(
                                text = "$usedText / $maxText · $countLabel cached",
                                style = MonoReadoutStyle.copy(color = StuDOSilverMuted, fontSize = 10.sp)
                            )
                        }
                    }
                    Text(
                        text = "MANAGE",
                        color = ChampagneGold,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showFirstTimeSetupDialog) {
        PostCaptureWatermarkSetupDialog(
            initialLimit = watermarkCacheLimit,
            onConfirm = { chosenLimit ->
                showFirstTimeSetupDialog = false
                onSetPostCaptureWatermarkEditing(true, chosenLimit)
            },
            onDismiss = {
                showFirstTimeSetupDialog = false
            }
        )
    }

    if (showStorageManagementDialog) {
        WatermarkStorageManagementDialog(
            currentLimit = watermarkCacheLimit,
            storageStats = storageStats,
            onSelectLimit = onSetWatermarkCacheLimit,
            onClearAll = onClearAllPrivateOriginals,
            onDismiss = { showStorageManagementDialog = false }
        )
    }
}

@Composable
fun PostCaptureWatermarkSetupDialog(
    initialLimit: WatermarkCacheLimit,
    onConfirm: (WatermarkCacheLimit) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedLimit by remember { mutableStateOf(initialLimit) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF181A22),
        title = {
            Text(
                text = "Enable Post-Capture Watermark Editing",
                color = StuDOWhite,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "When enabled, StuDO keeps a clean, unwatermarked original inside app-private storage (hidden from the system gallery) alongside your watermarked JPEG so you can adjust or remove the watermark anytime.",
                    color = StuDOSilver,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Text(
                    text = "Select maximum private cache storage limit:",
                    color = StuDOWhite,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                CacheLimitSelectorGrid(
                    selectedLimit = selectedLimit,
                    onSelectLimit = { selectedLimit = it }
                )
                Text(
                    text = "Note: StuDO automatically deletes the oldest cached private originals after reaching this limit. Your saved gallery photos remain intact.",
                    color = StuDOAmber,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedLimit) },
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold),
                modifier = Modifier.testTag("post_capture_setup_confirm_button")
            ) {
                Text(
                    text = "Enable (${selectedLimit.displayName})",
                    color = Color.Black,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("post_capture_setup_cancel_button")
            ) {
                Text("Cancel", color = StuDOSilverMuted, fontFamily = PlusJakartaSansFontFamily)
            }
        }
    )
}

@Composable
fun WatermarkStorageManagementDialog(
    currentLimit: WatermarkCacheLimit,
    storageStats: PrivateOriginalStorageStats,
    onSelectLimit: (WatermarkCacheLimit) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    val usedStr = PrivateOriginalStorageManager.formatStorageSize(storageStats.usedBytes)
    val maxStr = PrivateOriginalStorageManager.formatStorageSize(currentLimit.limitBytes)
    val progress = if (currentLimit.limitBytes > 0L) {
        (storageStats.usedBytes.toFloat() / currentLimit.limitBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF181A22),
        title = {
            Text(
                text = "Private Originals Storage",
                color = StuDOWhite,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsRoundedSurface(
                            cornerDp = 14.dp,
                            fillColor = Color.White.copy(alpha = 0.05f),
                            borderColor = Color.White.copy(alpha = 0.14f),
                            borderWidthDp = 0.8.dp
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Maximum allocated storage", color = StuDOSilverMuted, fontFamily = PlusJakartaSansFontFamily, fontSize = 11.sp)
                        Text(maxStr, color = ChampagneGold, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Currently used storage", color = StuDOSilverMuted, fontFamily = PlusJakartaSansFontFamily, fontSize = 11.sp)
                        Text(usedStr, color = StuDOWhite, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Retained original photos", color = StuDOSilverMuted, fontFamily = PlusJakartaSansFontFamily, fontSize = 11.sp)
                        Text(
                            text = "${storageStats.originalCount}",
                            color = StuDOWhite,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = ChampagneGold,
                        trackColor = Color.White.copy(alpha = 0.12f)
                    )
                }

                Text(
                    text = "Cache Limit (oldest private originals are automatically deleted after reaching this limit; gallery photos stay safe):",
                    color = StuDOSilver,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )

                CacheLimitSelectorGrid(
                    selectedLimit = currentLimit,
                    onSelectLimit = onSelectLimit
                )

                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    enabled = storageStats.originalCount > 0,
                    shape = StudioButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (storageStats.originalCount > 0) StuDORed else StuDOSilverMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("clear_private_originals_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (storageStats.originalCount > 0) {
                            "Clear All Private Originals (${storageStats.originalCount})"
                        } else {
                            "No Private Originals Stored"
                        },
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold),
                modifier = Modifier.testTag("watermark_storage_management_close_button")
            ) {
                Text("Done", color = Color.Black, fontFamily = PlusJakartaSansFontFamily, fontWeight = FontWeight.Bold)
            }
        }
    )

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color(0xFF1F212B),
            title = {
                Text(
                    text = "Clear all private originals?",
                    color = StuDOWhite,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes all ${storageStats.originalCount} cached clean originals (${usedStr}) from StuDO private storage. Your existing gallery photos will NOT be deleted, but their watermarks can no longer be non-destructively re-edited.",
                    color = StuDOSilver,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StuDORed),
                    modifier = Modifier.testTag("clear_private_originals_confirm_button")
                ) {
                    Text("Clear All", color = StuDOWhite, fontFamily = PlusJakartaSansFontFamily, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = StuDOSilverMuted, fontFamily = PlusJakartaSansFontFamily)
                }
            }
        )
    }
}

@Composable
private fun CacheLimitSelectorGrid(
    selectedLimit: WatermarkCacheLimit,
    onSelectLimit: (WatermarkCacheLimit) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WATERMARK_CACHE_LIMITS.chunked(3).forEach { rowLimits ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowLimits.forEach { limit ->
                    val isSelected = limit == selectedLimit
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(12.dp),
                                cornerRadius = 12.dp,
                                isActive = isSelected,
                                accentColor = ChampagneGold
                            )
                            .liquidTactileClickable { onSelectLimit(limit) }
                            .padding(vertical = 10.dp)
                            .testTag("cache_limit_option_${limit.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = limit.displayName,
                            color = if (isSelected) ChampagneGold else StuDOSilver,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiveWatermarkPreviewCard(
    watermarkConfig: WatermarkConfig,
    modifier: Modifier = Modifier,
    isScrollInProgress: () -> Boolean = { false }
) {
    val context = LocalContext.current
    var sampleImage by remember(watermarkConfig) {
        mutableStateOf(WatermarkPreviewCache.get(watermarkConfig))
    }

    LaunchedEffect(watermarkConfig) {
        val cached = WatermarkPreviewCache.get(watermarkConfig)
        if (cached != null) {
            if (sampleImage !== cached) sampleImage = cached
            return@LaunchedEffect
        }
        if (isScrollInProgress()) {
            snapshotFlow { isScrollInProgress() }.first { !it }
        }
        delay(40L)
        if (isScrollInProgress()) {
            snapshotFlow { isScrollInProgress() }.first { !it }
        }
        val rendered = WatermarkPreviewCache.getOrRender(context, watermarkConfig)
        if (rendered != null) {
            sampleImage = rendered
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .settingsRoundedSurface(
                cornerDp = 16.dp,
                fillColor = PreviewContainerBg,
                borderColor = CardBorderMidColor,
                borderWidthDp = 1.dp
            )
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LIVE WATERMARK PREVIEW",
                style = PreviewHeaderTitleStyle
            )
            Text(
                text = watermarkConfig.style.displayName,
                style = PreviewStyleNameStyle
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(PreviewInnerShape)
                .background(PreviewPlaceholderBg),
            contentAlignment = Alignment.Center
        ) {
            val image = sampleImage
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = "Live Watermark Preview",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "Loading watermark preview...",
                    style = PreviewLoadingStyle
                )
            }
        }
    }
}

@Composable
fun VideoQualityCard(
    supportedQualities: List<VideoQualityOption>,
    selectedQuality: VideoQualityOption,
    onSelectQuality: (VideoQualityOption) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val availableQualities = supportedQualities.ifEmpty { DEFAULT_VIDEO_QUALITIES }
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.VIDEO_RESOLUTION,
            title = "Video Resolution",
            topic = SettingsInfoTopic.VIDEO_RESOLUTION,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = availableQualities,
            selectedOption = selectedQuality.takeIf { it in availableQualities } ?: availableQualities.first(),
            labelProvider = { it.shortLabel },
            onSelect = onSelectQuality,
            useMonospace = true,
            fontSize = 11.5.sp,
            itemTagProvider = { "settings_video_quality_${it.name.lowercase()}" }
        )
    }
}

@Composable
fun VideoFpsCard(
    supportedFps: List<VideoFpsOption>,
    selectedFps: VideoFpsOption,
    onSelectFps: (VideoFpsOption) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val availableFps = supportedFps.ifEmpty { DEFAULT_VIDEO_FPS }
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.FRAMERATE,
            title = "Target Framerate",
            topic = SettingsInfoTopic.TARGET_FRAMERATE,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = availableFps,
            selectedOption = selectedFps.takeIf { it in availableFps } ?: availableFps.first(),
            labelProvider = { fpsOption ->
                when (fpsOption) {
                    VideoFpsOption.FPS_AUTO -> "Auto"
                    VideoFpsOption.FPS_24 -> "24 FPS"
                    VideoFpsOption.FPS_30 -> "30 FPS"
                    VideoFpsOption.FPS_60 -> "60 FPS"
                    VideoFpsOption.FPS_120 -> "120 FPS"
                }
            },
            onSelect = onSelectFps,
            useMonospace = true,
            fontSize = 11.sp,
            itemTagProvider = { "settings_video_fps_${it.name.lowercase()}" }
        )
    }
}

private fun framingGridPillLabel(option: GridOption): String {
    return when (option) {
        GridOption.OFF -> "Off"
        GridOption.GOLDEN_RATIO -> "Phi"
        else -> option.shortLabel
    }
}

@Composable
fun FramingGridCard(
    selectedGrid: GridOption,
    onSelectGrid: (GridOption) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.FRAMING_GRID,
            title = "Framing Grid",
            topic = SettingsInfoTopic.FRAMING_GRID,
            onShowInfo = onShowInfo,
            trailingBadge = {
                Text(
                    text = framingGridPillLabel(selectedGrid),
                    style = MonoBadgeStyle
                )
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("settings_grid_horizontal_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GRID_OPTIONS.forEach { option ->
                val isSelected = option == selectedGrid
                val label = framingGridPillLabel(option)
                Column(
                    modifier = Modifier
                        .widthIn(min = 56.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(16.dp),
                            cornerRadius = 16.dp,
                            isActive = isSelected,
                            accentColor = ChampagneGold
                        )
                        .liquidTactileClickable(role = Role.RadioButton) {
                            onSelectGrid(option)
                        }
                        .semantics { selected = isSelected }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("settings_grid_option_${option.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FramingGridPreviewGlyph(
                        grid = option,
                        tint = if (isSelected) ChampagneGold else StuDOSilver
                    )
                    Text(
                        text = label,
                        color = if (isSelected) ChampagneGold else StuDOSilverMuted,
                        fontFamily = if (option == GridOption.THIRDS || option == GridOption.FOUR_BY_FOUR || option == GridOption.SQUARE || option == GridOption.CINEMA_239) {
                            JetBrainsMonoFontFamily
                        } else {
                            PlusJakartaSansFontFamily
                        },
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
fun AspectRatioCard(
    selectedRatio: CaptureAspectRatio,
    onSelectAspectRatio: (CaptureAspectRatio) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.ASPECT_RATIO,
            title = "Aspect Ratio",
            topic = SettingsInfoTopic.ASPECT_RATIO,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = ASPECT_RATIO_OPTIONS,
            selectedOption = selectedRatio.takeIf { it in ASPECT_RATIO_OPTIONS } ?: ASPECT_RATIO_OPTIONS.first(),
            labelProvider = { it.displayName },
            onSelect = onSelectAspectRatio,
            useMonospace = true,
            fontSize = 11.5.sp,
            itemTagProvider = { "settings_aspect_${it.name.lowercase()}" }
        )
    }
}

@Composable
fun CaptureTimerCard(
    selectedTimer: CaptureTimer,
    onSelectTimer: (CaptureTimer) -> Unit,
    customTimerSeconds: Int = CaptureTimer.DEFAULT_CUSTOM_SECONDS,
    onSetCustomTimerSeconds: (Int) -> Unit = {},
    onShowInfo: (SettingsInfoTopic) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCustomTimerDialog by remember { mutableStateOf(false) }

    SettingsCard(modifier = modifier.animateContentSize(spring(dampingRatio = 0.82f, stiffness = 380f))) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.CAPTURE_TIMER,
            title = "Capture Timer",
            topic = SettingsInfoTopic.CAPTURE_TIMER,
            onShowInfo = onShowInfo,
            trailingBadge = if (selectedTimer == CaptureTimer.CUSTOM) {
                {
                    Text(
                        text = CaptureTimer.formatDuration(customTimerSeconds),
                        style = MonoBadgeStyle
                    )
                }
            } else null
        )

        SlidingLiquidPillSelector(
            options = CAPTURE_TIMERS,
            selectedOption = selectedTimer,
            labelProvider = { timer ->
                if (timer == CaptureTimer.CUSTOM && selectedTimer == CaptureTimer.CUSTOM) {
                    CaptureTimer.formatDuration(customTimerSeconds)
                } else {
                    timer.displayName
                }
            },
            onSelect = onSelectTimer,
            onReselectSelected = { chosen ->
                if (chosen == CaptureTimer.CUSTOM) {
                    showCustomTimerDialog = true
                }
            },
            useMonospace = true,
            fontSize = 10.5.sp,
            itemTagProvider = { "settings_timer_option_${it.name.lowercase()}" }
        )

        AnimatedVisibility(
            visible = selectedTimer == CaptureTimer.CUSTOM,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(150))
        ) {
            Column {
                Spacer(modifier = Modifier.height(6.dp))
                CustomTimerInlineAdjuster(
                    customSeconds = customTimerSeconds,
                    onCustomSecondsChanged = onSetCustomTimerSeconds,
                    onOpenExactInputDialog = { showCustomTimerDialog = true },
                    tagPrefix = "settings_custom_timer"
                )
            }
        }
    }

    if (showCustomTimerDialog) {
        CustomTimerPickerDialog(
            initialSeconds = customTimerSeconds,
            onConfirmSeconds = { seconds ->
                onSetCustomTimerSeconds(seconds)
                showCustomTimerDialog = false
            },
            onDismiss = { showCustomTimerDialog = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecycleBinSettingsCard(
    isStuDOBinEnabled: Boolean,
    onToggleStuDOBin: (Boolean) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    SettingsCard(modifier = modifier.testTag("settings_recycle_bin_card")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            haptic.tick()
                            onToggleStuDOBin(!isStuDOBinEnabled)
                        },
                        onLongClick = {
                            haptic.contextClick()
                            onShowInfo(SettingsInfoTopic.STUDO_BIN)
                        }
                    )
                    .padding(vertical = 4.dp)
                    .testTag("settings_title_${SettingsInfoTopic.STUDO_BIN.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StuDOGlyphIcon(
                    glyph = StuDOSettingGlyph.RECYCLE_BIN,
                    tint = if (isStuDOBinEnabled) ChampagneGold else StuDOSilver,
                    size = 18.dp,
                    contentDescription = "StuDO Bin"
                )
                Text(
                    text = "StuDO Bin",
                    style = CardTitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isStuDOBinEnabled) "ON" else "OFF",
                    color = if (isStuDOBinEnabled) ChampagneGold else StuDOSilverMuted,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Switch(
                    checked = isStuDOBinEnabled,
                    onCheckedChange = { checked ->
                        haptic.tick()
                        onToggleStuDOBin(checked)
                    },
                    colors = rememberSettingsSwitchColors(),
                    modifier = Modifier.testTag("settings_toggle_recycle_bin")
                )
            }
        }
    }
}

@Composable
fun VolumeKeyCard(
    volumeKeyAction: VolumeKeyAction,
    onSelectVolumeKeyAction: (VolumeKeyAction) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.VOLUME_BUTTONS,
            title = "Volume Buttons Function",
            topic = SettingsInfoTopic.VOLUME_BUTTONS,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = VOLUME_KEY_ACTIONS,
            selectedOption = volumeKeyAction,
            labelProvider = { action ->
                when (action) {
                    VolumeKeyAction.SHUTTER -> "Shutter"
                    VolumeKeyAction.ZOOM -> "Zoom"
                    VolumeKeyAction.SYSTEM -> "Volume"
                }
            },
            onSelect = onSelectVolumeKeyAction,
            useMonospace = false,
            fontSize = 11.5.sp,
            itemTagProvider = { "settings_volume_option_${it.name.lowercase()}" }
        )
    }
}

@Composable
fun CapturePriorityCard(
    selectedPriority: CapturePriority,
    actualConfiguredSize: android.util.Size?,
    onSelectPriority: (CapturePriority) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.CAPTURE_PRIORITY,
            title = "Capture Priority",
            topic = SettingsInfoTopic.CAPTURE_PRIORITY,
            onShowInfo = onShowInfo
        )

        SlidingLiquidPillSelector(
            options = CAPTURE_PRIORITIES,
            selectedOption = selectedPriority,
            labelProvider = { priority ->
                when (priority) {
                    CapturePriority.QUALITY -> "Hi-Res Detail"
                    CapturePriority.LATENCY -> "Standard"
                }
            },
            onSelect = onSelectPriority,
            useMonospace = false,
            fontSize = 11.sp,
            itemTagProvider = { "settings_priority_${it.name.lowercase()}" }
        )

        actualConfiguredSize?.let { actualRes ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsRoundedSurface(
                        cornerDp = 10.dp,
                        fillColor = Color.White.copy(alpha = 0.04f),
                        borderColor = CardBorderBottomColor,
                        borderWidthDp = 0.8.dp
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("settings_active_stream_readout")
            ) {
                Text(
                    text = "Active Session Stream",
                    style = CardCompactSubtitleStyle
                )
                Text(
                    text = "${actualRes.width} × ${actualRes.height}",
                    style = MonoBadgeStyle
                )
            }
        }
    }
}

@Composable
fun OemEnhancementCard(
    activeAdapterName: String,
    oemEnhancementMode: OemEnhancementMode,
    onSelectMode: (OemEnhancementMode) -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsCard(modifier = modifier) {
        SettingsTitleWithInfoHeader(
            glyph = StuDOSettingGlyph.PROCESSING_ENGINE,
            title = "Camera Processing Engine",
            topic = SettingsInfoTopic.PROCESSING_ENGINE,
            onShowInfo = onShowInfo,
            tint = ChampagneGold
        )

        Text(
            text = "Active: $activeAdapterName",
            color = ChampagneGold,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        SlidingLiquidPillSelector(
            options = OEM_ENHANCEMENT_MODES,
            selectedOption = oemEnhancementMode,
            labelProvider = { it.displayName },
            onSelect = onSelectMode,
            useMonospace = false,
            fontSize = 11.5.sp,
            itemTagProvider = { "settings_oem_mode_${it.name.lowercase()}" }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AboutHardwareCard(
    onVersionTapped: () -> Unit,
    onShowInfo: (SettingsInfoTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    SettingsCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        haptic.tick()
                        onVersionTapped()
                    },
                    onLongClick = {
                        haptic.contextClick()
                        onShowInfo(SettingsInfoTopic.ABOUT_HARDWARE)
                    }
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_title_${SettingsInfoTopic.ABOUT_HARDWARE.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StuDOLogo(
                    size = 38.dp,
                    isDarkTheme = true,
                    contentDescription = "StuDO Pro Camera Logo"
                )
                Text(
                    text = "STU•D•O Pro Camera",
                    style = AboutTitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .liquidGlassChipSurface(
                        shape = RoundedCornerShape(10.dp),
                        cornerRadius = 10.dp,
                        isActive = true,
                        accentColor = ChampagneGold
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "v2.0 Pro",
                    style = AboutVersionStyle
                )
            }
        }
    }
}

/**
 * Floating frosted Liquid Glass detail card revealed via press-and-hold on any setting title.
 * Tapping anywhere on the screen or scrolling immediately dismisses it.
 */
@Composable
fun SettingsInfoModalOverlay(
    topic: SettingsInfoTopic,
    settingsState: SettingsUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    val dynamicDetail = remember(topic, settingsState) {
        when (topic) {
            SettingsInfoTopic.PHOTO_RESOLUTION -> {
                val opt = settingsState.availableResolutionOptions.firstOrNull { it.resolution == settingsState.photoResolution }
                val stream = settingsState.actualConfiguredResolution?.let { "${it.width} × ${it.height}" }
                buildString {
                    if (opt != null) append("Selected: ${opt.title} (${opt.dimensionsText})")
                    if (stream != null) {
                        if (isNotEmpty()) append(" · ")
                        append("Stream: $stream")
                    }
                }.ifEmpty { null }
            }
            SettingsInfoTopic.PROCESSING_ENGINE -> "Active Engine: ${settingsState.activeOemAdapterName}"
            SettingsInfoTopic.CAPTURE_PRIORITY -> settingsState.actualConfiguredResolution?.let {
                "Active Session Stream: ${it.width} × ${it.height}"
            }
            SettingsInfoTopic.WATERMARK -> if (settingsState.isPostCaptureWatermarkEditingEnabled) {
                "Private cache limit: ${settingsState.watermarkCacheLimit.displayName} (${settingsState.privateOriginalStorageStats.originalCount} cached)"
            } else {
                "Current style: ${settingsState.watermarkConfig.style.displayName}"
            }
            else -> null
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .liquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    cornerRadius = 24.dp,
                    topColor = Color(0xE016161A),
                    bottomColor = Color(0xE016161A),
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.14f,
                    warmHighlightAlpha = 0.36f,
                    activeGlowColor = ChampagneGold
                )
                .drawWithCache {
                    val radiusPx = 24.dp.toPx()
                    val strokePx = 1.dp.toPx()
                    val half = strokePx * 0.5f
                    val cr = CornerRadius(radiusPx, radiusPx)
                    val borderBrush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to ChampagneGold.copy(alpha = 0.85f),
                            0.45f to ChampagneGold.copy(alpha = 0.42f),
                            1.0f to ChampagneGold.copy(alpha = 0.18f)
                        ),
                        startY = 0f,
                        endY = size.height
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRoundRect(
                            brush = borderBrush,
                            topLeft = Offset(half, half),
                            size = Size(
                                (size.width - strokePx).coerceAtLeast(0f),
                                (size.height - strokePx).coerceAtLeast(0f)
                            ),
                            cornerRadius = cr,
                            style = Stroke(width = strokePx)
                        )
                    }
                }
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .testTag("settings_info_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassChipSurface(
                                shape = CircleShape,
                                cornerRadius = 17.dp,
                                isActive = true,
                                accentColor = ChampagneGold
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        StuDOGlyphIcon(
                            glyph = topic.glyph,
                            tint = ChampagneGold,
                            size = 18.dp
                        )
                    }
                    Column {
                        Text(
                            text = topic.title,
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = topic.badge,
                            color = ChampagneGold,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 17.dp,
                            isActive = false
                        )
                        .liquidTactileClickable {
                            haptic.tick()
                            onDismiss()
                        }
                        .testTag("settings_info_sheet_close"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close info",
                        tint = StuDOWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = topic.explanation,
                color = StuDOSilver,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            if (!dynamicDetail.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsRoundedSurface(
                            cornerDp = 12.dp,
                            fillColor = Color.White.copy(alpha = 0.06f),
                            borderColor = ChampagneGold.copy(alpha = 0.28f),
                            borderWidthDp = 0.8.dp
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = dynamicDetail,
                        color = ChampagneGold,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
