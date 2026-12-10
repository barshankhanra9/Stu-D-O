package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CameraUiState
import com.example.model.DualCaptureLayout
import com.example.model.DualSplitAxis
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOCarbon
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite

private val DualGlassFillTop = Color(0xB816161A)
private val DualGlassFillBottom = Color(0xCC101014)

/**
 * Floating Liquid Glass overlays for Concurrent Dual Capture:
 * - Graceful Liquid Glass hardware-unsupported alert card when device lacks concurrent Front + Rear support
 * - Floating Liquid Glass frame-layout bar: Split Screen, Glass PiP Card, Lens Bubble, Split Axis, Swap Cameras
 * - Dual Video encoding progress pill
 */
@Composable
fun DualCaptureHudOverlay(
    uiState: CameraUiState,
    onSelectLayout: (DualCaptureLayout) -> Unit,
    onToggleSplitAxis: () -> Unit,
    onSwapCameras: () -> Unit,
    onReturnToPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberStuDOHaptic(LocalStuDOHapticsEnabled.current)

    Box(modifier = modifier.fillMaxSize()) {
        if (!uiState.isDualCameraSupported) {
            // Graceful Liquid Glass Unsupported Alert Card
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 340.dp)
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(24.dp),
                        cornerRadius = 24.dp,
                        topColor = DualGlassFillTop,
                        bottomColor = DualGlassFillBottom,
                        activeGlowColor = ChampagneGold
                    )
                    .padding(20.dp)
                    .testTag("dual_unsupported_card"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(ChampagneGold.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideocamOff,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.dual_unsupported_title),
                    color = StuDOWhite,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = uiState.dualCameraUnsupportedMessage
                        ?: stringResource(R.string.dual_unsupported_body),
                    color = StuDOSilverMuted,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(ChampagneGold)
                        .clickable(role = Role.Button) {
                            haptic.tick()
                            onReturnToPhoto()
                        }
                        .padding(horizontal = 22.dp)
                        .testTag("dual_unsupported_return_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.dual_return_to_photo),
                        color = StuDOCarbon,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            return@Box
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.isDualCaptureEncoding) {
                Row(
                    modifier = Modifier
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            cornerRadius = 20.dp,
                            topColor = DualGlassFillTop,
                            bottomColor = DualGlassFillBottom,
                            activeGlowColor = ChampagneGold
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("dual_encoding_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = ChampagneGold,
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = stringResource(R.string.dual_video_saving),
                        color = ChampagneGold,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                // Contextual sub-pill above the frame-layout bar:
                // - Split Screen: 50/50 orientation toggle (Vertical Stack / Horizontal Side)
                // - Glass PiP / Lens Bubble: subtle drag hint
                if (!uiState.isRecordingVideo) {
                    if (uiState.dualCaptureLayout == DualCaptureLayout.SPLIT_SCREEN) {
                        val isSideBySide = uiState.dualSplitAxis == DualSplitAxis.SIDE_BY_SIDE
                        val axisLabel = if (isSideBySide) {
                            stringResource(R.string.dual_split_horizontal)
                        } else {
                            stringResource(R.string.dual_split_vertical)
                        }
                        Box(
                            modifier = Modifier
                                .liquidGlassChipSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    cornerRadius = 14.dp,
                                    isActive = isSideBySide,
                                    isEnabled = true,
                                    accentColor = ChampagneGold
                                )
                                .liquidTactileClickable {
                                    haptic.tick()
                                    onToggleSplitAxis()
                                }
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                .testTag("dual_split_axis_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "50/50 · $axisLabel",
                                color = if (isSideBySide) ChampagneGold else StuDOSilver.copy(alpha = 0.90f),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.dual_drag_hint),
                            color = StuDOSilver.copy(alpha = 0.85f),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .liquidGlassSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    cornerRadius = 14.dp,
                                    topColor = DualGlassFillTop,
                                    bottomColor = DualGlassFillBottom
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("dual_drag_hint")
                        )
                    }
                }

                // Floating Liquid Glass Frame-Layout Bar + Swap Cameras
                val swapRotation by animateFloatAsState(
                    targetValue = if (uiState.isDualCameraSwapped) 180f else 0f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                    label = "dual_swap_rotation"
                )
                val swapCd = stringResource(R.string.dual_swap_cd)

                Row(
                    modifier = Modifier
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(24.dp),
                            cornerRadius = 24.dp,
                            topColor = DualGlassFillTop,
                            bottomColor = DualGlassFillBottom,
                            activeGlowColor = if (uiState.isRecordingVideo) ChampagneGold else null
                        )
                        .padding(horizontal = 7.dp, vertical = 5.dp)
                        .testTag("dual_layout_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DualLayoutChip(
                        layout = DualCaptureLayout.SPLIT_SCREEN,
                        label = stringResource(R.string.dual_layout_split),
                        selected = uiState.dualCaptureLayout == DualCaptureLayout.SPLIT_SCREEN,
                        onClick = {
                            haptic.tick()
                            onSelectLayout(DualCaptureLayout.SPLIT_SCREEN)
                        },
                        modifier = Modifier.testTag("dual_layout_split")
                    )
                    DualLayoutChip(
                        layout = DualCaptureLayout.GLASS_PIP,
                        label = stringResource(R.string.dual_layout_pip),
                        selected = uiState.dualCaptureLayout == DualCaptureLayout.GLASS_PIP,
                        onClick = {
                            haptic.tick()
                            onSelectLayout(DualCaptureLayout.GLASS_PIP)
                        },
                        modifier = Modifier.testTag("dual_layout_pip")
                    )
                    DualLayoutChip(
                        layout = DualCaptureLayout.LENS_BUBBLE,
                        label = stringResource(R.string.dual_layout_bubble),
                        selected = uiState.dualCaptureLayout == DualCaptureLayout.LENS_BUBBLE,
                        onClick = {
                            haptic.tick()
                            onSelectLayout(DualCaptureLayout.LENS_BUBBLE)
                        },
                        modifier = Modifier.testTag("dual_layout_bubble")
                    )

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                    )

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidGlassChipSurface(
                                shape = CircleShape,
                                cornerRadius = 17.dp,
                                isActive = uiState.isDualCameraSwapped,
                                isEnabled = true,
                                accentColor = ChampagneGold
                            )
                            .liquidTactileClickable {
                                haptic.tick()
                                onSwapCameras()
                            }
                            .semantics { contentDescription = swapCd }
                            .testTag("dual_swap_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapVert,
                            contentDescription = swapCd,
                            tint = if (uiState.isDualCameraSwapped) ChampagneGold else StuDOWhite,
                            modifier = Modifier
                                .size(17.dp)
                                .graphicsLayer { rotationZ = swapRotation }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DualLayoutChip(
    layout: DualCaptureLayout,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (selected) ChampagneGold else StuDOSilver
    Row(
        modifier = modifier
            .height(34.dp)
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(14.dp),
                cornerRadius = 14.dp,
                isActive = selected,
                isEnabled = true,
                accentColor = ChampagneGold
            )
            .liquidTactileClickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.size(13.dp)) {
            val s = size.minDimension
            val stroke = 1.5.dp.toPx()
            when (layout) {
                DualCaptureLayout.SPLIT_SCREEN -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(s * 0.12f, s * 0.12f),
                        size = Size(s * 0.76f, s * 0.76f),
                        cornerRadius = CornerRadius(s * 0.14f, s * 0.14f),
                        style = Stroke(width = stroke)
                    )
                    drawLine(
                        color = tint,
                        start = Offset(s * 0.14f, s * 0.50f),
                        end = Offset(s * 0.86f, s * 0.50f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
                DualCaptureLayout.GLASS_PIP -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(s * 0.10f, s * 0.14f),
                        size = Size(s * 0.80f, s * 0.72f),
                        cornerRadius = CornerRadius(s * 0.14f, s * 0.14f),
                        style = Stroke(width = stroke)
                    )
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(s * 0.52f, s * 0.24f),
                        size = Size(s * 0.28f, s * 0.34f),
                        cornerRadius = CornerRadius(s * 0.08f, s * 0.08f),
                        style = Stroke(width = stroke * 0.9f)
                    )
                }
                DualCaptureLayout.LENS_BUBBLE -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(s * 0.10f, s * 0.14f),
                        size = Size(s * 0.80f, s * 0.72f),
                        cornerRadius = CornerRadius(s * 0.14f, s * 0.14f),
                        style = Stroke(width = stroke)
                    )
                    drawCircle(
                        color = tint,
                        radius = s * 0.19f,
                        center = Offset(s * 0.66f, s * 0.40f),
                        style = Stroke(width = stroke * 0.95f)
                    )
                }
            }
        }
        Text(
            text = label,
            color = tint,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
