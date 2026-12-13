package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.example.mode.TimelapseModeController
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDOGreen
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlin.math.abs
import kotlin.math.roundToInt

private val MoreDrawerFrostedFill = Color(0xB816161A) // rgba(22, 22, 26, 0.72)
private val MoreDrawerFrostedBottom = Color(0xCC101014)

/**
 * Floating frosted Liquid Glass 3x3 mode grid card expanding smoothly above the bottom mode dock
 * with damped spring physics (dampingRatio = 0.75f).
 */
@Composable
fun MoreModeLiquidGlassDrawer(
    expanded: Boolean,
    activeMode: CameraMode,
    supportedSlowMotionFps: List<Int>,
    onSelectMode: (CameraMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val drawerSpringFloat = spring<Float>(
        dampingRatio = 0.75f,
        stiffness = Spring.StiffnessMediumLow
    )
    val drawerSpringSize = spring<androidx.compose.ui.unit.IntSize>(
        dampingRatio = 0.75f,
        stiffness = Spring.StiffnessMediumLow
    )
    val drawerCd = stringResource(R.string.more_drawer_cd)

    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(animationSpec = tween(180)) +
            scaleIn(
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(0.82f, 1.0f),
                animationSpec = drawerSpringFloat
            ) +
            expandVertically(
                expandFrom = Alignment.Bottom,
                animationSpec = drawerSpringSize
            ),
        exit = fadeOut(animationSpec = tween(140)) +
            scaleOut(
                targetScale = 0.88f,
                transformOrigin = TransformOrigin(0.82f, 1.0f),
                animationSpec = drawerSpringFloat
            ) +
            shrinkVertically(
                shrinkTowards = Alignment.Bottom,
                animationSpec = drawerSpringSize
            ),
        modifier = modifier
    ) {
        val slowMoSubtitle = remember(supportedSlowMotionFps) {
            val highSpeed = supportedSlowMotionFps.filter { it >= 120 }.sorted()
            when {
                highSpeed.containsAll(listOf(120, 240)) -> "120 / 240 FPS"
                highSpeed.isNotEmpty() -> "${highSpeed.joinToString(" / ")} FPS"
                else -> "60 FPS"
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 372.dp)
                .liquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    cornerRadius = 24.dp,
                    topColor = MoreDrawerFrostedFill,
                    bottomColor = MoreDrawerFrostedBottom,
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.34f,
                    warmHighlightAlpha = 0.06f,
                    specularSheenAlpha = 0.16f,
                    internalShadowAlpha = 0.22f
                )
                .drawBehind {
                    // Explicit 1dp specular top border highlight along upper edge
                    val strokePx = 1.dp.toPx()
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.06f),
                                Color.White.copy(alpha = 0.44f),
                                ChampagneGold.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.06f)
                            )
                        ),
                        start = Offset(20.dp.toPx(), strokePx * 0.5f),
                        end = Offset(size.width - 20.dp.toPx(), strokePx * 0.5f),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                }
                .padding(12.dp)
                .semantics { contentDescription = drawerCd }
                .testTag("more_mode_drawer"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Row 1: PANORAMA | TIMELAPSE | SLOW-MO
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MoreModeTile(
                    title = stringResource(R.string.mode_panorama),
                    subtitle = stringResource(R.string.mode_panorama_sub),
                    glyph = MoreModeGlyph.PANORAMA,
                    isSelected = activeMode == CameraMode.PANORAMA,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.PANORAMA) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_panorama")
                )
                MoreModeTile(
                    title = stringResource(R.string.mode_timelapse),
                    subtitle = stringResource(R.string.mode_timelapse_sub),
                    glyph = MoreModeGlyph.TIMELAPSE,
                    isSelected = activeMode == CameraMode.TIMELAPSE,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.TIMELAPSE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_timelapse")
                )
                MoreModeTile(
                    title = stringResource(R.string.mode_slow_mo),
                    subtitle = slowMoSubtitle,
                    glyph = MoreModeGlyph.SLOW_MO,
                    isSelected = activeMode == CameraMode.SLOW_MOTION,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.SLOW_MOTION) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_slow_mo")
                )
            }

            // Row 2: SPORTS | DUAL CAM PHOTO | DUAL CAM VIDEO
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MoreModeTile(
                    title = stringResource(R.string.mode_sports),
                    subtitle = stringResource(R.string.mode_sports_sub),
                    glyph = MoreModeGlyph.SPORTS,
                    isSelected = activeMode == CameraMode.SPORTS,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.SPORTS) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_sports")
                )
                MoreModeTile(
                    title = stringResource(R.string.mode_dual_cam_photo),
                    subtitle = stringResource(R.string.mode_dual_cam_sub),
                    glyph = MoreModeGlyph.DUAL_CAM_PHOTO,
                    isSelected = activeMode == CameraMode.DUAL_PHOTO,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.DUAL_PHOTO) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_dual_photo")
                )
                MoreModeTile(
                    title = stringResource(R.string.mode_dual_cam_video),
                    subtitle = stringResource(R.string.mode_dual_cam_sub),
                    glyph = MoreModeGlyph.DUAL_CAM_VIDEO,
                    isSelected = activeMode == CameraMode.DUAL_VIDEO,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.DUAL_VIDEO) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_dual_video")
                )
            }

            // Row 3: SPOT COLOR PHOTO | SPOT COLOR VIDEO | Spacer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MoreModeTile(
                    title = stringResource(R.string.mode_spot_color_photo),
                    subtitle = stringResource(R.string.mode_spot_color_sub),
                    glyph = MoreModeGlyph.SPOT_COLOR_PHOTO,
                    isSelected = activeMode == CameraMode.SPOT_COLOR_PHOTO,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.SPOT_COLOR_PHOTO) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_spot_color_photo")
                )
                MoreModeTile(
                    title = stringResource(R.string.mode_spot_color_video),
                    subtitle = stringResource(R.string.mode_spot_color_sub),
                    glyph = MoreModeGlyph.SPOT_COLOR_VIDEO,
                    isSelected = activeMode == CameraMode.SPOT_COLOR_VIDEO,
                    enabled = true,
                    onClick = { onSelectMode(CameraMode.SPOT_COLOR_VIDEO) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("more_tile_spot_color_video")
                )
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MoreModeTile(
    title: String,
    subtitle: String,
    glyph: MoreModeGlyph,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberStuDOHaptic(LocalStuDOHapticsEnabled.current)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1.0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "more_tile_scale"
    )
    val contentAlpha = if (enabled) 1f else 0.36f

    Box(
        modifier = modifier
            .heightIn(min = 82.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(16.dp),
                cornerRadius = 16.dp,
                isActive = isSelected,
                isEnabled = enabled,
                accentColor = ChampagneGold,
                inactiveTopAlpha = 0.44f,
                inactiveBottomAlpha = 0.62f,
                activeFillAlpha = 0.22f
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button
            ) {
                haptic.tick()
                onClick()
            }
            .padding(horizontal = 9.dp, vertical = 10.dp)
            .alpha(contentAlpha)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MoreModeGlyphIcon(
                    glyph = glyph,
                    tint = when {
                        !enabled -> StuDOSilverMuted
                        isSelected -> ChampagneGold
                        else -> StuDOWhite
                    },
                    size = 22.dp
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(ChampagneGold)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = when {
                        !enabled -> StuDOSilverMuted
                        isSelected -> ChampagneGold
                        else -> StuDOWhite
                    },
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (isSelected) ChampagneGold.copy(alpha = 0.85f) else StuDOSilverMuted,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Floating Liquid Glass Timelapse HUD:
 * - Interval selector pill (1s · 2s · 5s · 10s)
 * - Live elapsed -> output duration monospaced readout (00:40 -> 00:02)
 * - Encoding progress pill while writing 30 FPS MP4 via MediaCodec/MediaMuxer
 */
@Composable
fun TimelapseHudOverlay(
    uiState: CameraUiState,
    onSelectInterval: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (uiState.isTimelapseEncoding) {
            Row(
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        cornerRadius = 20.dp,
                        topColor = MoreDrawerFrostedFill,
                        bottomColor = MoreDrawerFrostedBottom,
                        activeGlowColor = ChampagneGold
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("timelapse_encoding_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = ChampagneGold,
                    strokeWidth = 2.dp
                )
                Text(
                    text = stringResource(R.string.timelapse_saving),
                    color = ChampagneGold,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            // Live elapsed -> output duration pill + interval selector
            Row(
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        cornerRadius = 22.dp,
                        topColor = MoreDrawerFrostedFill,
                        bottomColor = MoreDrawerFrostedBottom,
                        activeGlowColor = if (uiState.isTimelapseRecording) ChampagneGold else null
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("timelapse_hud_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("timelapse_duration_badge")
                ) {
                    if (uiState.isTimelapseRecording) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StuDORed)
                        )
                    }
                    Text(
                        text = uiState.timelapseDurationReadout,
                        color = if (uiState.isTimelapseRecording) ChampagneGold else StuDOWhite,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (uiState.isTimelapseRecording) {
                        Text(
                            text = "${uiState.timelapseFramesCaptured}F",
                            color = StuDOSilverMuted,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!uiState.isTimelapseRecording) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(16.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TimelapseModeController.INTERVAL_OPTIONS_SECONDS.forEach { sec ->
                            val selected = uiState.timelapseIntervalSeconds == sec
                            Box(
                                modifier = Modifier
                                    .liquidGlassChipSurface(
                                        shape = RoundedCornerShape(12.dp),
                                        cornerRadius = 12.dp,
                                        isActive = selected,
                                        isEnabled = true,
                                        accentColor = ChampagneGold
                                    )
                                    .liquidTactileClickable { onSelectInterval(sec) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("timelapse_interval_${sec}s"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${sec}s",
                                    color = if (selected) ChampagneGold else StuDOSilver,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Central Liquid Glass Panorama alignment bar with 15-degree tick track, vertical tilt level dot,
 * live frame counter, and frosted "Stitching Panorama..." progress pill.
 */
@Composable
fun PanoramaHudOverlay(
    uiState: CameraUiState,
    modifier: Modifier = Modifier
) {
    val maxYawDegrees = (uiState.panoramaMaxFrames - 1).coerceAtLeast(1) * uiState.panoramaTargetStepDegrees
    val sweepProgress by animateFloatAsState(
        targetValue = (uiState.panoramaYawDegrees / maxYawDegrees).coerceIn(-1f, 1f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "panorama_sweep_progress"
    )
    val tiltNormalized by animateFloatAsState(
        targetValue = (uiState.panoramaTiltDegrees / 20f).coerceIn(-1f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
        label = "panorama_tilt_dot"
    )
    val isLevel = abs(uiState.panoramaTiltDegrees) <= 3.5f
    val dotColor by animateColorAsState(
        targetValue = when {
            !uiState.isPanoramaCapturing -> StuDOSilverMuted
            isLevel -> StuDOGreen
            abs(uiState.panoramaTiltDegrees) <= 8f -> ChampagneGold
            else -> StuDORed
        },
        animationSpec = tween(180),
        label = "panorama_tilt_dot_color"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.isPanoramaStitching) {
            Row(
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        cornerRadius = 22.dp,
                        topColor = MoreDrawerFrostedFill,
                        bottomColor = MoreDrawerFrostedBottom,
                        activeGlowColor = ChampagneGold
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("panorama_stitching_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = ChampagneGold,
                    strokeWidth = 2.dp
                )
                Text(
                    text = stringResource(R.string.panorama_stitching),
                    color = StuDOWhite,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            // Central Liquid Glass Horizon Alignment Bar + Tilt Level Dot
            Column(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        cornerRadius = 18.dp,
                        topColor = MoreDrawerFrostedFill,
                        bottomColor = MoreDrawerFrostedBottom,
                        activeGlowColor = if (uiState.isPanoramaCapturing) ChampagneGold else null
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("panorama_horizon_bar"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                ) {
                    val cy = size.height * 0.5f
                    val startX = 12.dp.toPx()
                    val endX = size.width - 12.dp.toPx()
                    val trackW = (endX - startX).coerceAtLeast(1f)

                    // Horizon baseline
                    drawLine(
                        color = Color.White.copy(alpha = 0.24f),
                        start = Offset(startX, cy),
                        end = Offset(endX, cy),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // 15-degree frame step ticks
                    val steps = (uiState.panoramaMaxFrames - 1).coerceAtLeast(1)
                    for (i in 0..steps) {
                        val tx = startX + trackW * (i.toFloat() / steps)
                        val isCapturedTick = i < uiState.panoramaFramesCaptured
                        drawLine(
                            color = if (isCapturedTick) ChampagneGold else Color.White.copy(alpha = 0.28f),
                            start = Offset(tx, cy - 5.dp.toPx()),
                            end = Offset(tx, cy + 5.dp.toPx()),
                            strokeWidth = if (isCapturedTick) 1.8.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Active sweep progress bar
                    val progressWidth = trackW * abs(sweepProgress)
                    if (uiState.isPanoramaCapturing && progressWidth > 2f) {
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(ChampagneGold.copy(alpha = 0.5f), ChampagneGold)
                            ),
                            start = Offset(startX, cy),
                            end = Offset(startX + progressWidth, cy),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Level target ring at center horizon
                    val indicatorX = (startX + trackW * abs(sweepProgress)).coerceIn(startX, endX)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.35f),
                        radius = 7.dp.toPx(),
                        center = Offset(indicatorX, cy),
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // Live tilt level dot
                    val maxTiltOffset = (size.height * 0.34f)
                    val dotY = cy + tiltNormalized * maxTiltOffset
                    drawCircle(
                        color = dotColor,
                        radius = 4.5.dp.toPx(),
                        center = Offset(indicatorX, dotY)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (uiState.isPanoramaCapturing) {
                            "${uiState.panoramaFramesCaptured}/${uiState.panoramaMaxFrames}"
                        } else {
                            stringResource(R.string.mode_panorama_sub)
                        },
                        color = if (uiState.isPanoramaCapturing) ChampagneGold else StuDOSilverMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (uiState.isPanoramaCapturing) {
                            "${abs(uiState.panoramaYawDegrees).roundToInt()}° · ${if (isLevel) "LEVEL" else "TILT ${uiState.panoramaTiltDegrees.roundToInt()}°"}"
                        } else {
                            stringResource(R.string.panorama_sweep_hint)
                        },
                        color = if (uiState.isPanoramaCapturing && isLevel) StuDOGreen else StuDOSilver,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Floating Liquid Glass Sports / Action Burst HUD above the shutter:
 * - Hidden when idle to keep the Sports viewfinder clean.
 * - While actively holding the shutter button, displays a compact frosted Liquid Glass
 *   `BURST • 01`, `BURST • 02` counter pill, fading out immediately on release.
 */
@Composable
fun SportsHudOverlay(
    uiState: CameraUiState,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = uiState.isSportsBurstActive,
        enter = fadeIn(tween(110)),
        exit = fadeOut(tween(110)),
        modifier = modifier
    ) {
        val burstText = stringResource(
            R.string.sports_hud_burst_counter,
            uiState.sportsBurstCount.coerceAtLeast(1)
        )
        Row(
            modifier = Modifier
                .liquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    cornerRadius = 20.dp,
                    topColor = MoreDrawerFrostedFill,
                    bottomColor = MoreDrawerFrostedBottom,
                    activeGlowColor = ChampagneGold
                )
                .padding(horizontal = 14.dp, vertical = 7.dp)
                .testTag("sports_hud_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(ChampagneGold)
            )
            Text(
                text = burstText,
                color = ChampagneGold,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
