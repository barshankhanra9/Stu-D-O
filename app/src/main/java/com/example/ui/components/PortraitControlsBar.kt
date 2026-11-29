package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CameraUiState
import com.example.model.PortraitApertureFormatter
import com.example.model.PortraitCaptureTier
import com.example.model.PortraitDepthSource
import com.example.model.PortraitPreviewStrategy
import com.example.model.PortraitSubjectModelStatus
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDOGreen
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlin.math.abs
import kotlin.math.roundToInt

private data class PortraitPresetOption(
    val label: String,
    val intensity: Float
)

private val PORTRAIT_PRESET_OPTIONS = listOf(
    PortraitPresetOption("f/1.4", 1.0f),
    PortraitPresetOption("f/2.0", 0.854f),
    PortraitPresetOption("f/2.8", 0.715f),
    PortraitPresetOption("f/4.0", 0.570f),
    PortraitPresetOption("f/5.6", 0.432f),
    PortraitPresetOption("f/8.0", 0.284f)
)

private const val APERTURE_SCALE_MIN_INTENSITY = 0.284f // f/8.0
private const val APERTURE_SCALE_MAX_INTENSITY = 1.0f   // f/1.4
private const val APERTURE_SCALE_TICK_COUNT = 21

@Composable
fun PortraitControlsBar(
    uiState: CameraUiState,
    onBlurIntensityChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberStuDOHaptic(uiState.isHapticFeedbackEnabled)
    val fStopText = PortraitApertureFormatter.formatFStop(uiState.portraitBlurIntensity)
    val blurPct = (uiState.portraitBlurIntensity * 100f).roundToInt().coerceIn(0, 100)

    val depthBadgeText = when {
        uiState.portraitPreviewStrategy == PortraitPreviewStrategy.NATIVE_OEM_BOKEH ||
            uiState.portraitCaptureTier == PortraitCaptureTier.CAMERA_X_BOKEH ->
            stringResource(R.string.portrait_tier_oem_bokeh)
        uiState.portraitDepthSource == PortraitDepthSource.HARDWARE_DEPTH ->
            stringResource(R.string.portrait_depth_hardware)
        uiState.portraitDepthSource == PortraitDepthSource.HYBRID ->
            stringResource(R.string.portrait_depth_hybrid)
        uiState.portraitSubjectModelStatus == PortraitSubjectModelStatus.READY ||
            uiState.portraitCaptureTier == PortraitCaptureTier.MLKIT_SUBJECT_SEGMENTATION ->
            stringResource(R.string.portrait_tier_subject_ai)
        else -> stringResource(R.string.portrait_depth_ai)
    }

    val subjectText = when {
        uiState.portraitSubjectCount > 1 -> stringResource(R.string.portrait_subject_multiple, uiState.portraitSubjectCount)
        uiState.isPortraitSubjectDetected -> stringResource(R.string.portrait_subject_single)
        else -> stringResource(R.string.portrait_subject_searching)
    }
    val isDepthActive = uiState.portraitDepthSource != PortraitDepthSource.AI_SEGMENTATION ||
        uiState.portraitSubjectModelStatus == PortraitSubjectModelStatus.READY ||
        uiState.portraitCaptureTier == PortraitCaptureTier.MLKIT_SUBJECT_SEGMENTATION

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .liquidGlassSurface(
                shape = RoundedCornerShape(22.dp),
                cornerRadius = 22.dp,
                topColor = LiquidGlassSurfaceFill,
                bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                borderWidth = 1.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f,
                specularSheenAlpha = 0.14f
            )
            .pointerInput(Unit) { detectTapGestures { /* absorb taps inside portrait panel */ } }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("portrait_controls_bar")
    ) {
        // Header row: Aperture readout on left + scale range on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.BlurOn,
                    contentDescription = stringResource(R.string.portrait_blur_label),
                    tint = ChampagneGold,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = fStopText,
                    color = StuDOWhite,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("portrait_aperture_readout")
                )
                Text(
                    text = "$blurPct%",
                    color = ChampagneGold,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "f/1.4 – f/8.0",
                color = StuDOSilverMuted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(modifier = Modifier.height(7.dp))

        // Cleanly spaced, equal matching glass pills: SUBJECT AI & Frame Subject
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 30.dp)
                    .liquidGlassChipSurface(
                        shape = RoundedCornerShape(14.dp),
                        cornerRadius = 14.dp,
                        isActive = isDepthActive,
                        accentColor = ChampagneGold,
                        activeFillAlpha = 0.20f
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("portrait_depth_source_chip"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = depthBadgeText.uppercase(),
                    color = if (isDepthActive) ChampagneGold else StuDOSilver,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 30.dp)
                    .liquidGlassChipSurface(
                        shape = RoundedCornerShape(14.dp),
                        cornerRadius = 14.dp,
                        isActive = uiState.isPortraitSubjectDetected,
                        accentColor = ChampagneGold,
                        activeFillAlpha = 0.20f
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("portrait_subject_status_chip"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (uiState.isPortraitSubjectDetected) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(StuDOGreen)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PersonSearch,
                            contentDescription = subjectText,
                            tint = StuDOSilverMuted,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    if (uiState.isPortraitSubjectDetected) {
                        Icon(
                            imageVector = Icons.Default.CenterFocusStrong,
                            contentDescription = subjectText,
                            tint = ChampagneGold,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = subjectText,
                        color = if (uiState.isPortraitSubjectDetected) ChampagneGold else StuDOSilverMuted,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Tick-marked glass aperture scale (f/1.4 to f/8.0) with CLOCK_TICK haptics
        val sliderCd = stringResource(R.string.portrait_aperture_cd, fStopText)
        GlassApertureScale(
            intensity = uiState.portraitBlurIntensity,
            contentDescriptionText = sliderCd,
            onIntensityChanged = { newIntensity, tickCrossed ->
                if (tickCrossed) haptic.tick()
                onBlurIntensityChanged(newIntensity)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("portrait_blur_slider")
        )

        Spacer(modifier = Modifier.height(7.dp))

        // Quick optical aperture stop pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PORTRAIT_PRESET_OPTIONS.forEach { preset ->
                val isSelected = abs(uiState.portraitBlurIntensity - preset.intensity) < 0.06f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(11.dp),
                            cornerRadius = 11.dp,
                            isActive = isSelected,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(role = Role.RadioButton) {
                            haptic.tick()
                            onBlurIntensityChanged(preset.intensity)
                        }
                        .padding(vertical = 5.dp)
                        .testTag("portrait_preset_${preset.label.replace("/", "_")}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = preset.label,
                        color = if (isSelected) ChampagneGold else StuDOSilverMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Subtle watchdog / model download badge when live shader pauses on low-end devices
        // or while Subject Segmentation GMS module finishes downloading asynchronously
        if (uiState.isPortraitLiveBlurPausedByWatchdog ||
            uiState.portraitSubjectModelStatus == PortraitSubjectModelStatus.DOWNLOADING
        ) {
            Spacer(modifier = Modifier.height(7.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isPortraitLiveBlurPausedByWatchdog) {
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(10.dp),
                                cornerRadius = 10.dp,
                                isActive = true,
                                accentColor = StuDOAmber,
                                activeFillAlpha = 0.16f
                            )
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                            .testTag("portrait_watchdog_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.portrait_watchdog_badge),
                            color = StuDOAmber,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (uiState.portraitSubjectModelStatus == PortraitSubjectModelStatus.DOWNLOADING) {
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(10.dp),
                                cornerRadius = 10.dp,
                                isActive = true,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.16f
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("portrait_subject_download_badge")
                    ) {
                        Text(
                            text = stringResource(
                                R.string.portrait_model_downloading,
                                uiState.portraitSubjectModelProgress
                            ),
                            color = ChampagneGold,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassApertureScale(
    intensity: Float,
    contentDescriptionText: String,
    onIntensityChanged: (intensity: Float, tickCrossed: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestCallback by rememberUpdatedState(onIntensityChanged)
    val normalizedFraction = remember(intensity) {
        ((APERTURE_SCALE_MAX_INTENSITY - intensity) /
            (APERTURE_SCALE_MAX_INTENSITY - APERTURE_SCALE_MIN_INTENSITY)).coerceIn(0f, 1f)
    }
    var lastTickBucket by remember {
        mutableIntStateOf((normalizedFraction * (APERTURE_SCALE_TICK_COUNT - 1)).roundToInt())
    }

    fun updateFromX(xPx: Float, widthPx: Float, horizontalPadPx: Float) {
        val usable = (widthPx - horizontalPadPx * 2f).coerceAtLeast(1f)
        val frac = ((xPx - horizontalPadPx) / usable).coerceIn(0f, 1f)
        val bucket = (frac * (APERTURE_SCALE_TICK_COUNT - 1)).roundToInt()
        val ticked = bucket != lastTickBucket
        lastTickBucket = bucket
        val nextIntensity = (APERTURE_SCALE_MAX_INTENSITY -
            frac * (APERTURE_SCALE_MAX_INTENSITY - APERTURE_SCALE_MIN_INTENSITY))
            .coerceIn(APERTURE_SCALE_MIN_INTENSITY, APERTURE_SCALE_MAX_INTENSITY)
        latestCallback(nextIntensity, ticked)
    }

    Box(
        modifier = modifier
            .height(38.dp)
            .liquidGlassRecessedTrack(
                shape = RoundedCornerShape(14.dp),
                cornerRadius = 14.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f,
                enableLiveBackdropBlur = false
            )
            .semantics { contentDescription = contentDescriptionText }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    updateFromX(offset.x, size.width.toFloat(), 14.dp.toPx())
                }
            }
            .pointerInput(Unit) {
                var dragStartX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        dragStartX = start.x
                        updateFromX(dragStartX, size.width.toFloat(), 14.dp.toPx())
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragStartX += dragAmount
                        updateFromX(dragStartX, size.width.toFloat(), 14.dp.toPx())
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val hPad = 14.dp.toPx()
            val usableWidth = (size.width - hPad * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val thumbX = hPad + normalizedFraction * usableWidth

            // Soft Champagne Gold inner radial glow around active aperture position
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ChampagneGold.copy(alpha = 0.26f),
                        ChampagneGold.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(thumbX, centerY),
                    radius = 28.dp.toPx()
                ),
                radius = 28.dp.toPx(),
                center = Offset(thumbX, centerY)
            )

            // Tick marks (21 ticks: 6 major stops f/1.4..f/8.0 + 15 minor intermediate ticks)
            for (i in 0 until APERTURE_SCALE_TICK_COUNT) {
                val frac = i.toFloat() / (APERTURE_SCALE_TICK_COUNT - 1).toFloat()
                val x = hPad + frac * usableWidth
                val isMajor = i % 4 == 0
                val distFromThumb = abs(x - thumbX)
                val isNearThumb = distFromThumb < 18.dp.toPx()
                val tickHalfH = if (isMajor) 9.5.dp.toPx() else 5.dp.toPx()
                val tickColor = when {
                    isNearThumb -> ChampagneGold.copy(alpha = 0.95f)
                    isMajor -> Color.White.copy(alpha = 0.65f)
                    else -> Color.White.copy(alpha = 0.26f)
                }
                drawLine(
                    color = tickColor,
                    start = Offset(x, centerY - tickHalfH),
                    end = Offset(x, centerY + tickHalfH),
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Active Champagne Gold needle & frosted jewel cap
            drawLine(
                color = ChampagneGold,
                start = Offset(thumbX, centerY - 12.5.dp.toPx()),
                end = Offset(thumbX, centerY + 12.5.dp.toPx()),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = Color.White,
                radius = 3.2.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = ChampagneGold,
                radius = 1.6.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
        }
    }
}

