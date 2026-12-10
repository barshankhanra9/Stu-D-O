package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CameraUiState
import com.example.model.SpotColorLoupeState
import com.example.model.SpotColorPreset
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlin.math.roundToInt

private val SpotGlassFillTop = Color(0xB816161A)
private val SpotGlassFillBottom = Color(0xCC101014)

/**
 * Floating Liquid Glass eyedropper color-loupe preview anchored above the tapped viewfinder coordinate.
 */
@Composable
fun SpotColorLoupeOverlay(
    loupe: SpotColorLoupeState,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }

        AnimatedVisibility(
            visible = loupe.isVisible,
            enter = fadeIn() + scaleIn(
                initialScale = 0.78f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut() + scaleOut(targetScale = 0.85f)
        ) {
            val tapX = (loupe.normalizedX.coerceIn(0f, 1f) * maxW)
            val tapY = (loupe.normalizedY.coerceIn(0f, 1f) * maxH)

            val pillW = with(density) { 126.dp.toPx() }
            val pillH = with(density) { 38.dp.toPx() }
            val gap = with(density) { 20.dp.toPx() }
            val pillX = (tapX - pillW * 0.5f).coerceIn(12f, (maxW - pillW - 12f).coerceAtLeast(12f))
            val pillY = (tapY - pillH - gap).let { candidate ->
                if (candidate < 12f) (tapY + gap).coerceAtMost((maxH - pillH - 12f).coerceAtLeast(12f)) else candidate
            }

            Box(modifier = Modifier.fillMaxSize()) {
                // Crisp target crosshair ring directly at sampled pixel
                val ringRadius = with(density) { 12.dp.toPx() }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.92f),
                        radius = ringRadius,
                        center = Offset(tapX, tapY),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                    drawCircle(
                        color = Color(loupe.sampledColorArgb),
                        radius = 4.dp.toPx(),
                        center = Offset(tapX, tapY)
                    )
                }

                // Floating Liquid Glass color-loupe preview pill
                Row(
                    modifier = Modifier
                        .offset { IntOffset(pillX.roundToInt(), pillY.roundToInt()) }
                        .height(38.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(19.dp),
                            cornerRadius = 19.dp,
                            topColor = SpotGlassFillTop,
                            bottomColor = SpotGlassFillBottom,
                            activeGlowColor = Color(loupe.sampledColorArgb)
                        )
                        .padding(horizontal = 10.dp)
                        .testTag("spot_color_loupe"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(loupe.sampledColorArgb))
                            .border(1.dp, Color.White.copy(alpha = 0.75f), CircleShape)
                    )
                    Text(
                        text = "${loupe.sampledHex} · ${loupe.sampledHueDegrees.roundToInt()}°",
                        color = StuDOWhite,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Compact bottom frosted Liquid Glass bar for Spot Color mode:
 * - Quick preset swatch dots (Red, Champagne Gold, Blue, Green) + active custom eyedropper dot
 * - Color Tolerance / Range slider (10% to 60%)
 * - Tap-to-pick hint & encoding progress pill
 */
@Composable
fun SpotColorHudOverlay(
    uiState: CameraUiState,
    onSelectPreset: (SpotColorPreset) -> Unit,
    onToleranceChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = rememberStuDOHaptic(LocalStuDOHapticsEnabled.current)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (uiState.isSpotColorEncoding) {
            Row(
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        cornerRadius = 20.dp,
                        topColor = SpotGlassFillTop,
                        bottomColor = SpotGlassFillBottom,
                        activeGlowColor = ChampagneGold
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("spot_color_encoding_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = ChampagneGold,
                    strokeWidth = 2.dp
                )
                Text(
                    text = stringResource(R.string.spot_video_saving),
                    color = ChampagneGold,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            return@Column
        }

        if (!uiState.isRecordingVideo) {
            Text(
                text = stringResource(R.string.spot_eyedropper_hint),
                color = StuDOSilver.copy(alpha = 0.86f),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(14.dp),
                        cornerRadius = 14.dp,
                        topColor = SpotGlassFillTop,
                        bottomColor = SpotGlassFillBottom
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("spot_eyedropper_hint")
            )
        }

        // Frosted Glass Swatch + Tolerance Control Pill
        Row(
            modifier = Modifier
                .widthIn(max = 368.dp)
                .fillMaxWidth()
                .liquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    cornerRadius = 24.dp,
                    topColor = SpotGlassFillTop,
                    bottomColor = SpotGlassFillBottom,
                    activeGlowColor = Color(uiState.spotColorTargetArgb)
                )
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("spot_color_control_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Quick preset dots (Red, Champagne Gold, Blue, Green) + Custom Eyedropper dot if sampled
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpotColorPreset.entries.forEach { preset ->
                    val isSelected = uiState.spotColorSelectedPreset == preset
                    val presetTag = "spot_preset_${preset.name.lowercase()}"
                    SpotSwatchDot(
                        color = preset.color,
                        selected = isSelected,
                        contentDesc = preset.displayName,
                        onClick = {
                            haptic.tick()
                            onSelectPreset(preset)
                        },
                        modifier = Modifier.testTag(presetTag)
                    )
                }

                if (uiState.spotColorSelectedPreset == null) {
                    SpotSwatchDot(
                        color = Color(uiState.spotColorTargetArgb),
                        selected = true,
                        contentDesc = stringResource(R.string.spot_custom_color),
                        onClick = {},
                        modifier = Modifier.testTag("spot_custom_swatch_dot")
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(Color.White.copy(alpha = 0.16f))
            )

            // Subtle Color Tolerance / Range Slider (10% .. 60%)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.spot_tolerance_label),
                        color = StuDOSilverMuted,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        text = "${uiState.spotColorTolerancePercent.roundToInt()}%",
                        color = Color(uiState.spotColorTargetArgb),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Slider(
                    value = uiState.spotColorTolerancePercent.coerceIn(10f, 60f),
                    onValueChange = onToleranceChanged,
                    valueRange = 10f..60f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(uiState.spotColorTargetArgb),
                        activeTrackColor = Color(uiState.spotColorTargetArgb),
                        inactiveTrackColor = Color.White.copy(alpha = 0.20f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .testTag("spot_tolerance_slider")
                )
            }
        }
    }
}

@Composable
private fun SpotSwatchDot(
    color: Color,
    selected: Boolean,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.14f else 1.0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "spot_swatch_scale"
    )
    val ringWidth by animateDpAsState(
        targetValue = if (selected) 2.dp else 1.dp,
        label = "spot_swatch_ring"
    )

    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(color)
                .border(
                    width = ringWidth,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.34f),
                    shape = CircleShape
                )
        )
    }
}
