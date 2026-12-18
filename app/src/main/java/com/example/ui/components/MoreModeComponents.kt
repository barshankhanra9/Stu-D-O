package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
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
import com.example.model.PanoramaDirection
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
private val PanoramaGlassFill = Color(0xA616161A) // rgba(22, 22, 26, 0.65)
private val PanoramaGlassBottom = Color(0xBF111115)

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
 * Multi-direction Liquid Glass Panorama HUD:
 * - Frosted Liquid Glass guide strip (`rgba(22, 22, 26, 0.65)`, `16.dp` radius, `1.dp` specular border)
 * - Dynamically oriented horizontally (AUTO / L->R / R->L) or vertically (B->T / T->B)
 * - Live stitched preview building inside the glass container
 * - Champagne Gold (#E2B144) center alignment hairline + live pitch-level indicator dot
 * - `"KEEP LEVEL"` warning pill when off-axis tilt exceeds `4°`
 * - 4-way directional arrows in `AUTO-DETECTING` & animated Champagne Gold sweep chevron when locked
 */
@Composable
fun PanoramaHudOverlay(
    uiState: CameraUiState,
    livePreviewBitmap: Bitmap? = null,
    modifier: Modifier = Modifier
) {
    val direction = uiState.panoramaDirection
    val isVertical = direction.isVertical
    val maxAngle = uiState.panoramaMaxAngleDegrees.coerceAtLeast(30f)
    val sweepFraction by animateFloatAsState(
        targetValue = (uiState.panoramaSweepAngleDegrees / maxAngle).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "panorama_sweep_fraction"
    )
    val tiltNormalized by animateFloatAsState(
        targetValue = (uiState.panoramaTiltDegrees / 12f).coerceIn(-1f, 1f),
        animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMedium),
        label = "panorama_tilt_dot"
    )
    val keepLevelWarning = uiState.isPanoramaCapturing &&
        (uiState.panoramaKeepLevelWarning || abs(uiState.panoramaTiltDegrees) > 4.0f)
    val isLevel = abs(uiState.panoramaTiltDegrees) <= 2.5f

    val dotColor by animateColorAsState(
        targetValue = when {
            !uiState.isPanoramaCapturing -> StuDOSilverMuted
            keepLevelWarning -> StuDORed
            isLevel -> StuDOGreen
            else -> ChampagneGold
        },
        animationSpec = tween(160),
        label = "panorama_tilt_dot_color"
    )

    val chevronTransition = rememberInfiniteTransition(label = "panorama_chevron_pulse")
    val chevronPhase by chevronTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "panorama_chevron_phase"
    )

    val previewImageBitmap = remember(livePreviewBitmap) {
        livePreviewBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }

    val autoDetectingLabel = stringResource(R.string.panorama_auto_detecting)
    val keepLevelLabel = stringResource(R.string.panorama_keep_level)
    val angleText = "${uiState.panoramaSweepAngleDegrees.roundToInt().coerceIn(0, 180)}° / ${maxAngle.roundToInt()}°"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.isPanoramaStitching) {
            Row(
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        cornerRadius = 22.dp,
                        topColor = PanoramaGlassFill,
                        bottomColor = PanoramaGlassBottom,
                        borderWidth = 1.dp,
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
            // Top Status + Keep Level Warning Pill
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            topColor = PanoramaGlassFill,
                            bottomColor = PanoramaGlassBottom,
                            borderWidth = 1.dp,
                            activeGlowColor = if (uiState.isPanoramaCapturing && direction.isLocked) ChampagneGold else null
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("panorama_direction_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val dirBadgeText = when {
                        !uiState.isPanoramaCapturing || direction == PanoramaDirection.AUTO_DETECTING -> autoDetectingLabel
                        else -> direction.displayLabel
                    }
                    Text(
                        text = dirBadgeText,
                        color = if (uiState.isPanoramaCapturing && direction.isLocked) ChampagneGold else StuDOWhite,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        maxLines = 1
                    )
                    if (uiState.isPanoramaCapturing) {
                        Text(
                            text = angleText,
                            color = StuDOSilver,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                AnimatedVisibility(
                    visible = keepLevelWarning,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.92f),
                    exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f)
                ) {
                    Row(
                        modifier = Modifier
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                topColor = Color(0xCC2A1214),
                                bottomColor = Color(0xD91A0C0E),
                                borderWidth = 1.dp,
                                activeGlowColor = StuDORed
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("panorama_keep_level_warning"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(StuDORed)
                        )
                        Text(
                            text = keepLevelLabel,
                            color = StuDOAmber,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isVertical) {
                // Vertical Liquid Glass Guide Container (Bottom -> Top / Top -> Bottom)
                Box(
                    modifier = Modifier
                        .width(96.dp)
                        .height(300.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(16.dp),
                            cornerRadius = 16.dp,
                            topColor = PanoramaGlassFill,
                            bottomColor = PanoramaGlassBottom,
                            borderWidth = 1.dp,
                            coolHighlightAlpha = 0.36f,
                            warmHighlightAlpha = 0.08f,
                            specularSheenAlpha = 0.16f,
                            activeGlowColor = when {
                                keepLevelWarning -> StuDOAmber
                                uiState.isPanoramaCapturing -> ChampagneGold
                                else -> null
                            }
                        )
                        .padding(8.dp)
                        .testTag("panorama_guide_strip")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.30f))
                    ) {
                        if (previewImageBitmap != null && uiState.isPanoramaCapturing) {
                            val align = if (direction == PanoramaDirection.BOTTOM_TO_TOP) {
                                Alignment.BottomCenter
                            } else {
                                Alignment.TopCenter
                            }
                            val fillFrac = sweepFraction.coerceIn(0.08f, 1f)
                            Image(
                                bitmap = previewImageBitmap,
                                contentDescription = stringResource(R.string.mode_panorama),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .align(align)
                                    .fillMaxWidth()
                                    .fillMaxHeight(fillFrac)
                                    .testTag("panorama_live_preview_image")
                            )
                        }

                        // Center vertical Champagne Gold alignment hairline + level dot + animated chevron
                        PanoramaGuideCanvas(
                            direction = direction,
                            isCapturing = uiState.isPanoramaCapturing,
                            sweepFraction = sweepFraction,
                            tiltNormalized = tiltNormalized,
                            dotColor = dotColor,
                            chevronPhase = chevronPhase,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(12.dp),
                            cornerRadius = 12.dp,
                            topColor = PanoramaGlassFill,
                            bottomColor = PanoramaGlassBottom,
                            borderWidth = 1.dp
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${uiState.panoramaFramesCaptured}/${uiState.panoramaMaxFrames} FRAMES",
                        color = ChampagneGold,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                // Horizontal Liquid Glass Guide Container (Auto-Detecting / L -> R / R -> L)
                Column(
                    modifier = Modifier
                        .widthIn(max = 340.dp)
                        .fillMaxWidth()
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(16.dp),
                            cornerRadius = 16.dp,
                            topColor = PanoramaGlassFill,
                            bottomColor = PanoramaGlassBottom,
                            borderWidth = 1.dp,
                            coolHighlightAlpha = 0.36f,
                            warmHighlightAlpha = 0.08f,
                            specularSheenAlpha = 0.16f,
                            activeGlowColor = when {
                                keepLevelWarning -> StuDOAmber
                                uiState.isPanoramaCapturing -> ChampagneGold
                                else -> null
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                        .testTag("panorama_horizon_bar"),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.30f))
                            .testTag("panorama_guide_strip")
                    ) {
                        if (previewImageBitmap != null && uiState.isPanoramaCapturing) {
                            val align = if (direction == PanoramaDirection.RIGHT_TO_LEFT) {
                                Alignment.CenterEnd
                            } else {
                                Alignment.CenterStart
                            }
                            val fillFrac = sweepFraction.coerceIn(0.06f, 1f)
                            Image(
                                bitmap = previewImageBitmap,
                                contentDescription = stringResource(R.string.mode_panorama),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .align(align)
                                    .fillMaxHeight()
                                    .fillMaxWidth(fillFrac)
                                    .testTag("panorama_live_preview_image")
                            )
                        }

                        // Center horizontal Champagne Gold alignment hairline + 4-way arrows / chevron + pitch dot
                        PanoramaGuideCanvas(
                            direction = direction,
                            isCapturing = uiState.isPanoramaCapturing,
                            sweepFraction = sweepFraction,
                            tiltNormalized = tiltNormalized,
                            dotColor = dotColor,
                            chevronPhase = chevronPhase,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Subtle 4-way directional arrows when idle or AUTO-DETECTING
                        if (!uiState.isPanoramaCapturing || direction == PanoramaDirection.AUTO_DETECTING) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("panorama_auto_arrows")
                            ) {
                                Text(
                                    text = "←",
                                    color = ChampagneGold.copy(alpha = 0.78f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                Text(
                                    text = "→",
                                    color = ChampagneGold.copy(alpha = 0.78f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                                Text(
                                    text = "↑",
                                    color = ChampagneGold.copy(alpha = 0.72f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopCenter)
                                )
                                Text(
                                    text = "↓",
                                    color = ChampagneGold.copy(alpha = 0.72f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (uiState.isPanoramaCapturing) {
                                "${uiState.panoramaFramesCaptured}/${uiState.panoramaMaxFrames} FRAMES"
                            } else {
                                stringResource(R.string.mode_panorama_sub)
                            },
                            color = if (uiState.isPanoramaCapturing) ChampagneGold else StuDOSilverMuted,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when {
                                keepLevelWarning -> "$keepLevelLabel (${uiState.panoramaTiltDegrees.roundToInt()}°)"
                                uiState.isPanoramaCapturing && direction == PanoramaDirection.AUTO_DETECTING ->
                                    stringResource(R.string.panorama_auto_hint)
                                uiState.isPanoramaCapturing ->
                                    stringResource(R.string.panorama_sweep_hint)
                                else -> stringResource(R.string.panorama_auto_hint)
                            },
                            color = when {
                                keepLevelWarning -> StuDOAmber
                                uiState.isPanoramaCapturing && isLevel -> StuDOGreen
                                else -> StuDOSilver
                            },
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
}

@Composable
private fun PanoramaGuideCanvas(
    direction: PanoramaDirection,
    isCapturing: Boolean,
    sweepFraction: Float,
    tiltNormalized: Float,
    dotColor: Color,
    chevronPhase: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.testTag("panorama_directional_chevron")) {
        val isVertical = direction.isVertical
        if (!isVertical) {
            val cy = size.height * 0.5f
            val padX = 12.dp.toPx()
            val startX = padX
            val endX = (size.width - padX).coerceAtLeast(startX + 1f)
            val spanX = endX - startX

            // Soft glow + crisp Champagne Gold center alignment hairline
            drawLine(
                color = ChampagneGold.copy(alpha = 0.22f),
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = 3.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = ChampagneGold.copy(alpha = 0.84f),
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = 1.25.dp.toPx(),
                cap = StrokeCap.Round
            )

            val indicatorX = when {
                !isCapturing || direction == PanoramaDirection.AUTO_DETECTING -> size.width * 0.5f
                direction == PanoramaDirection.RIGHT_TO_LEFT -> (endX - spanX * sweepFraction).coerceIn(startX, endX)
                else -> (startX + spanX * sweepFraction).coerceIn(startX, endX)
            }

            // Target pitch-level ring centered on Champagne Gold hairline
            drawCircle(
                color = ChampagneGold.copy(alpha = 0.58f),
                radius = 7.dp.toPx(),
                center = Offset(indicatorX, cy),
                style = Stroke(width = 1.2.dp.toPx())
            )

            // Live pitch-level indicator dot
            val maxDeviationY = size.height * 0.34f
            val dotY = cy + tiltNormalized * maxDeviationY
            drawCircle(
                color = dotColor,
                radius = 4.2.dp.toPx(),
                center = Offset(indicatorX, dotY)
            )

            // Animated Champagne Gold directional chevron guiding sweep speed
            if (isCapturing && direction.isLocked) {
                val sign = if (direction == PanoramaDirection.RIGHT_TO_LEFT) -1f else 1f
                val drift = (chevronPhase - 0.5f) * 14.dp.toPx() * sign
                val chevX = (indicatorX + sign * 22.dp.toPx() + drift)
                    .coerceIn(padX + 6.dp.toPx(), size.width - padX - 6.dp.toPx())
                val chevAlpha = (1f - abs(chevronPhase - 0.5f) * 1.4f).coerceIn(0.35f, 1f)
                val halfH = 6.5.dp.toPx()
                val tipOffset = 6.dp.toPx() * sign
                val path = Path().apply {
                    moveTo(chevX - tipOffset * 0.4f, cy - halfH)
                    lineTo(chevX + tipOffset * 0.6f, cy)
                    lineTo(chevX - tipOffset * 0.4f, cy + halfH)
                }
                drawPath(
                    path = path,
                    color = ChampagneGold.copy(alpha = chevAlpha),
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        } else {
            val cx = size.width * 0.5f
            val padY = 14.dp.toPx()
            val startY = padY
            val endY = (size.height - padY).coerceAtLeast(startY + 1f)
            val spanY = endY - startY

            // Center vertical Champagne Gold alignment hairline
            drawLine(
                color = ChampagneGold.copy(alpha = 0.22f),
                start = Offset(cx, startY),
                end = Offset(cx, endY),
                strokeWidth = 3.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = ChampagneGold.copy(alpha = 0.84f),
                start = Offset(cx, startY),
                end = Offset(cx, endY),
                strokeWidth = 1.25.dp.toPx(),
                cap = StrokeCap.Round
            )

            val indicatorY = when {
                !isCapturing -> size.height * 0.5f
                direction == PanoramaDirection.BOTTOM_TO_TOP -> (endY - spanY * sweepFraction).coerceIn(startY, endY)
                else -> (startY + spanY * sweepFraction).coerceIn(startY, endY)
            }

            drawCircle(
                color = ChampagneGold.copy(alpha = 0.58f),
                radius = 7.dp.toPx(),
                center = Offset(cx, indicatorY),
                style = Stroke(width = 1.2.dp.toPx())
            )

            val maxDeviationX = size.width * 0.32f
            val dotX = cx + tiltNormalized * maxDeviationX
            drawCircle(
                color = dotColor,
                radius = 4.2.dp.toPx(),
                center = Offset(dotX, indicatorY)
            )

            if (isCapturing && direction.isLocked) {
                val sign = if (direction == PanoramaDirection.BOTTOM_TO_TOP) -1f else 1f
                val drift = (chevronPhase - 0.5f) * 14.dp.toPx() * sign
                val chevY = (indicatorY + sign * 22.dp.toPx() + drift)
                    .coerceIn(padY + 6.dp.toPx(), size.height - padY - 6.dp.toPx())
                val chevAlpha = (1f - abs(chevronPhase - 0.5f) * 1.4f).coerceIn(0.35f, 1f)
                val halfW = 6.5.dp.toPx()
                val tipOffset = 6.dp.toPx() * sign
                val path = Path().apply {
                    moveTo(cx - halfW, chevY - tipOffset * 0.4f)
                    lineTo(cx, chevY + tipOffset * 0.6f)
                    lineTo(cx + halfW, chevY - tipOffset * 0.4f)
                }
                drawPath(
                    path = path,
                    color = ChampagneGold.copy(alpha = chevAlpha),
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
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
