package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.StuDOWhite
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun FocusReticle(
    point: Offset,
    visible: Boolean,
    exposureIndex: Int,
    minExposureIndex: Int,
    maxExposureIndex: Int,
    exposureStep: Float,
    isExposureSupported: Boolean,
    onExposureChanged: (Int) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    isDimmed: Boolean = false,
    exposureResetTrigger: Long = 0L,
    exposureResetFromIndex: Int = exposureIndex,
    containerSize: IntSize = IntSize.Zero,
    onDragStateChanged: (Boolean) -> Unit = {},
    isSportsTrackingMode: Boolean = false
) {
    if (!visible) return

    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    val containerWidthPx = if (containerSize.width > 0) {
        containerSize.width.toFloat()
    } else {
        with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    }
    val containerHeightPx = if (containerSize.height > 0) {
        containerSize.height.toFloat()
    } else {
        with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    }

    val reticleSize = 64.dp
    val reticleSizePx = with(density) { reticleSize.toPx() }
    val halfReticlePx = reticleSizePx / 2f

    val sliderHeight = 140.dp
    val sliderWidth = 38.dp
    val sliderHeightPx = with(density) { sliderHeight.toPx() }
    val sliderWidthPx = with(density) { sliderWidth.toPx() }
    val handleSize = 28.dp
    val handleSizePx = with(density) { handleSize.toPx() }
    val verticalTrackPaddingPx = with(density) { 10.dp.toPx() }
    val trackTravelPx = (sliderHeightPx - handleSizePx - verticalTrackPaddingPx * 2f).coerceAtLeast(1f)
    val sliderGapPx = with(density) { 14.dp.toPx() }
    val edgeMarginPx = with(density) { 12.dp.toPx() }

    val sliderHitWidth = 48.dp
    val sliderHitWidthPx = with(density) { sliderHitWidth.toPx() }
    val scaleAnim = remember { Animatable(1.28f) }
    val initialSliderValue = remember(exposureResetTrigger) {
        if (exposureResetTrigger > 0L && exposureResetFromIndex != exposureIndex) {
            exposureResetFromIndex.toFloat()
        } else {
            exposureIndex.toFloat()
        }
    }
    val sliderFloatAnim = remember { Animatable(initialSliderValue) }
    var isDragging by remember { mutableStateOf(false) }
    var lastTapPoint by remember { mutableStateOf<Offset?>(null) }
    var lastHandledResetTrigger by remember { mutableLongStateOf(0L) }

    val currentExposureIndex by rememberUpdatedState(exposureIndex)
    val currentExposureResetTrigger by rememberUpdatedState(exposureResetTrigger)
    val currentOnExposureChanged by rememberUpdatedState(onExposureChanged)
    val currentOnInteraction by rememberUpdatedState(onInteraction)
    val currentOnDragStateChanged by rememberUpdatedState(onDragStateChanged)

    // Pop-in spring animation on every tap-to-focus coordinate change
    LaunchedEffect(point) {
        val isNewTap = lastTapPoint != point
        val isPendingReset = currentExposureResetTrigger != lastHandledResetTrigger
        lastTapPoint = point
        if (isNewTap) {
            if (!isDragging && !isPendingReset) {
                sliderFloatAnim.snapTo(currentExposureIndex.toFloat())
            }
            scaleAnim.snapTo(1.28f)
            scaleAnim.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(
                    dampingRatio = 0.70f,
                    stiffness = 420f
                )
            )
        }
    }

    // Spring-animate the Sun slider back to 0.0 EV on double-tap reset (or external EV update)
    LaunchedEffect(exposureResetTrigger, exposureIndex) {
        lastHandledResetTrigger = exposureResetTrigger
        if (!isDragging) {
            val target = exposureIndex.toFloat().coerceIn(
                minExposureIndex.toFloat(),
                maxExposureIndex.coerceAtLeast(minExposureIndex).toFloat()
            )
            if (abs(sliderFloatAnim.value - target) > 0.005f) {
                sliderFloatAnim.animateTo(
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = 0.68f,
                        stiffness = 300f
                    )
                )
            }
        }
    }

    // Fade to 30% opacity after 2s idle while keeping full brightness during interaction/drag
    val idleAlpha by animateFloatAsState(
        targetValue = if (isDimmed && !isDragging) 0.30f else 1.0f,
        animationSpec = tween(durationMillis = 280),
        label = "focus_reticle_idle_alpha"
    )

    // Flip Liquid Glass slider to the left side of the 64dp reticle when tapped near the right edge
    val spaceNeededOnRightPx = halfReticlePx + sliderGapPx + sliderWidthPx + edgeMarginPx
    val isNearRightEdge = (point.x + spaceNeededOnRightPx) > containerWidthPx
    val hitExtraPerSidePx = (sliderHitWidthPx - sliderWidthPx) / 2f
    val sliderOffsetXPx = if (isNearRightEdge) {
        -(sliderGapPx + sliderWidthPx + hitExtraPerSidePx)
    } else {
        reticleSizePx + sliderGapPx - hitExtraPerSidePx
    }

    // Clamp slider vertically so it remains completely inside the viewfinder bounds near top/bottom taps
    val reticleTopPx = (point.y - halfReticlePx).coerceIn(
        edgeMarginPx,
        (containerHeightPx - reticleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
    )
    val reticleLeftPx = (point.x - halfReticlePx).coerceIn(
        edgeMarginPx,
        (containerWidthPx - reticleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
    )
    val idealSliderTopInBox = halfReticlePx - (sliderHeightPx / 2f)
    val minSliderTopInBox = edgeMarginPx - reticleTopPx
    val maxSliderTopInBox = (containerHeightPx - sliderHeightPx - edgeMarginPx) - reticleTopPx
    val clampedSliderTopInBox = if (maxSliderTopInBox >= minSliderTopInBox) {
        idealSliderTopInBox.coerceIn(minSliderTopInBox, maxSliderTopInBox)
    } else {
        idealSliderTopInBox
    }

    val totalRange = (maxExposureIndex - minExposureIndex).coerceAtLeast(1)
    val continuousFloat = sliderFloatAnim.value.coerceIn(
        minExposureIndex.toFloat(),
        maxExposureIndex.coerceAtLeast(minExposureIndex).toFloat()
    )
    val continuousFraction = ((continuousFloat - minExposureIndex.toFloat()) / totalRange.toFloat()).coerceIn(0f, 1f)
    val zeroFraction = ((0f - minExposureIndex.toFloat()) / totalRange.toFloat()).coerceIn(0f, 1f)
    val sunCenterYPx = verticalTrackPaddingPx + (handleSizePx / 2f) + (1f - continuousFraction) * trackTravelPx
    val sunTopYPx = sunCenterYPx - (handleSizePx / 2f)
    val zeroCenterYPx = verticalTrackPaddingPx + (handleSizePx / 2f) + (1f - zeroFraction) * trackTravelPx

    val trackingPulse = if (isSportsTrackingMode) {
        val infiniteTransition = rememberInfiniteTransition(label = "sports_tracking_pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sports_tracking_scale"
        ).value
    } else {
        1f
    }

    Box(
        modifier = modifier
            .offset {
                IntOffset(
                    x = reticleLeftPx.roundToInt(),
                    y = reticleTopPx.roundToInt()
                )
            }
            .graphicsLayer {
                alpha = if (isSportsTrackingMode) 1f else idleAlpha
            }
            .testTag(if (isSportsTrackingMode) "sports_tracking_reticle" else "camera_focus_reticle")
    ) {
        // 1. Champagne Gold (#E2B144) Focus Reticle (Precision Rounded Square OR Sports Corner-Bracket [ + ] Tracker)
        Canvas(
            modifier = Modifier
                .size(reticleSize)
                .graphicsLayer {
                    scaleX = scaleAnim.value * trackingPulse
                    scaleY = scaleAnim.value * trackingPulse
                }
        ) {
            val w = size.width
            val h = size.height
            if (isSportsTrackingMode) {
                val bracketLen = 15.dp.toPx()
                val bracketStroke = 2.4.dp.toPx()
                val inset = bracketStroke / 2f
                val crossArm = 5.5.dp.toPx()
                val crossStroke = 1.8.dp.toPx()
                val cx = w / 2f
                val cy = h / 2f

                // Top-left corner bracket
                drawLine(ChampagneGold, Offset(inset, inset), Offset(bracketLen, inset), bracketStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(inset, inset), Offset(inset, bracketLen), bracketStroke, StrokeCap.Round)
                // Top-right corner bracket
                drawLine(ChampagneGold, Offset(w - bracketLen, inset), Offset(w - inset, inset), bracketStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(w - inset, inset), Offset(w - inset, bracketLen), bracketStroke, StrokeCap.Round)
                // Bottom-left corner bracket
                drawLine(ChampagneGold, Offset(inset, h - inset), Offset(bracketLen, h - inset), bracketStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(inset, h - bracketLen), Offset(inset, h - inset), bracketStroke, StrokeCap.Round)
                // Bottom-right corner bracket
                drawLine(ChampagneGold, Offset(w - bracketLen, h - inset), Offset(w - inset, h - inset), bracketStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(w - inset, h - bracketLen), Offset(w - inset, h - inset), bracketStroke, StrokeCap.Round)

                // Soft Champagne Gold inner halo
                drawRoundRect(
                    color = ChampagneGold.copy(alpha = 0.24f),
                    topLeft = Offset(5.dp.toPx(), 5.dp.toPx()),
                    size = Size(w - 10.dp.toPx(), h - 10.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 0.9.dp.toPx())
                )

                // Center [ + ] tracking crosshair
                drawLine(ChampagneGold, Offset(cx - crossArm, cy), Offset(cx + crossArm, cy), crossStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(cx, cy - crossArm), Offset(cx, cy + crossArm), crossStroke, StrokeCap.Round)
            } else {
                val cornerRadius = 14.dp.toPx()
                val frameStroke = 1.65.dp.toPx()
                val accentStroke = 2.4.dp.toPx()
                val tickLen = 7.dp.toPx()

                // Outer rounded-square frame
                drawRoundRect(
                    color = ChampagneGold.copy(alpha = 0.92f),
                    topLeft = Offset(frameStroke / 2f, frameStroke / 2f),
                    size = Size(w - frameStroke, h - frameStroke),
                    cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                    style = Stroke(width = frameStroke)
                )

                // Subtle inner Champagne Gold optical halo
                drawRoundRect(
                    color = ChampagneGold.copy(alpha = 0.22f),
                    topLeft = Offset(3.5.dp.toPx(), 3.5.dp.toPx()),
                    size = Size(w - 7.dp.toPx(), h - 7.dp.toPx()),
                    cornerRadius = CornerRadius((cornerRadius - 3.dp.toPx()).coerceAtLeast(4f)),
                    style = Stroke(width = 0.8.dp.toPx())
                )

                // Precision edge reticle ticks (top, bottom, left, right midpoints)
                drawLine(ChampagneGold, Offset(w / 2f, 0f), Offset(w / 2f, tickLen), accentStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(w / 2f, h), Offset(w / 2f, h - tickLen), accentStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(0f, h / 2f), Offset(tickLen, h / 2f), accentStroke, StrokeCap.Round)
                drawLine(ChampagneGold, Offset(w, h / 2f), Offset(w - tickLen, h / 2f), accentStroke, StrokeCap.Round)

                // Crisp center focal point
                drawCircle(
                    color = ChampagneGold,
                    radius = 2.2.dp.toPx(),
                    center = Offset(w / 2f, h / 2f)
                )
            }
        }

        // 2. Floating Vertical Liquid Glass Sun Exposure Slider (140dp tall, continuous drag)
        if (isExposureSupported && maxExposureIndex > minExposureIndex) {
            var lastDispatchedStep by remember { mutableIntStateOf(exposureIndex) }
            LaunchedEffect(exposureIndex, isDragging) {
                if (!isDragging) {
                    lastDispatchedStep = exposureIndex
                }
            }

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = sliderOffsetXPx.roundToInt(),
                            y = clampedSliderTopInBox.roundToInt()
                        )
                    }
                    .width(sliderHitWidth)
                    .height(sliderHeight)
            ) {
                // Interactive 48dp hit target wrapping the 38dp Liquid Glass Vertical Track Capsule
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(sliderHitWidth)
                        .height(sliderHeight)
                        // Key strictly on static hardware bounds so active drag NEVER resets mid-gesture
                        .pointerInput(minExposureIndex, maxExposureIndex, isExposureSupported) {
                            var continuousDragFloat = sliderFloatAnim.value
                            detectVerticalDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    continuousDragFloat = sliderFloatAnim.value.coerceIn(
                                        minExposureIndex.toFloat(),
                                        maxExposureIndex.toFloat()
                                    )
                                    lastDispatchedStep = currentExposureIndex
                                    currentOnDragStateChanged(true)
                                    currentOnInteraction()
                                },
                                onDragEnd = {
                                    isDragging = false
                                    currentOnDragStateChanged(false)
                                    currentOnInteraction()
                                    val target = lastDispatchedStep.toFloat()
                                    coroutineScope.launch {
                                        sliderFloatAnim.animateTo(
                                            targetValue = target,
                                            animationSpec = spring(
                                                dampingRatio = 0.72f,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                },
                                onDragCancel = {
                                    isDragging = false
                                    currentOnDragStateChanged(false)
                                    currentOnInteraction()
                                    val target = lastDispatchedStep.toFloat()
                                    coroutineScope.launch {
                                        sliderFloatAnim.animateTo(
                                            targetValue = target,
                                            animationSpec = spring(
                                                dampingRatio = 0.72f,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    currentOnDragStateChanged(true)
                                    currentOnInteraction()
                                    val evDelta = (-dragAmount / trackTravelPx) * totalRange.toFloat()
                                    continuousDragFloat = (continuousDragFloat + evDelta).coerceIn(
                                        minExposureIndex.toFloat(),
                                        maxExposureIndex.toFloat()
                                    )
                                    val targetFloat = continuousDragFloat
                                    coroutineScope.launch {
                                        sliderFloatAnim.snapTo(targetFloat)
                                    }
                                    val snappedInt = targetFloat.roundToInt()
                                        .coerceIn(minExposureIndex, maxExposureIndex)
                                    if (snappedInt != lastDispatchedStep) {
                                        lastDispatchedStep = snappedInt
                                        haptic.tick()
                                        currentOnExposureChanged(snappedInt)
                                    }
                                }
                            )
                        }
                        .testTag("on_focus_exposure_slider"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(sliderWidth)
                            .height(sliderHeight)
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(19.dp),
                                cornerRadius = 19.dp,
                                topColor = LiquidGlassSurfaceFill,
                                bottomColor = GlassObsidianBottom.copy(alpha = 0.62f),
                                borderWidth = 1.dp,
                                coolHighlightAlpha = 0.30f,
                                warmHighlightAlpha = 0.08f,
                                specularSheenAlpha = 0.16f,
                                activeGlowColor = if (isDragging || exposureIndex != 0) ChampagneGold else null,
                                enableLiveBackdropBlur = false
                            )
                    ) {
                    // Inner track line, 0.0 EV center detent tick, and continuous Champagne Gold fill bar
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val centerX = size.width / 2f
                        val topY = verticalTrackPaddingPx + (handleSizePx / 2f)
                        val bottomY = size.height - verticalTrackPaddingPx - (handleSizePx / 2f)

                        // Subtle translucent base track
                        drawLine(
                            color = Color.White.copy(alpha = 0.24f),
                            start = Offset(centerX, topY),
                            end = Offset(centerX, bottomY),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Center 0.0 EV horizontal reference tick
                        val tickHalfWidth = 5.5.dp.toPx()
                        drawLine(
                            color = Color.White.copy(alpha = 0.55f),
                            start = Offset(centerX - tickHalfWidth, zeroCenterYPx),
                            end = Offset(centerX + tickHalfWidth, zeroCenterYPx),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        // Active EV fill segment from 0.0 EV center to the continuous Sun thumb position
                        if (abs(sunCenterYPx - zeroCenterYPx) > 1f) {
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        ChampagneGold,
                                        ChampagneGold.copy(alpha = 0.78f)
                                    )
                                ),
                                start = Offset(centerX, zeroCenterYPx),
                                end = Offset(centerX, sunCenterYPx),
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    // Glowing Sun Handle moving pixel-continuously during drag and springing back on reset
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset { IntOffset(x = 0, y = sunTopYPx.roundToInt()) }
                            .size(handleSize)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFF28241C).copy(alpha = 0.92f),
                                        Color(0xFF14151A).copy(alpha = 0.96f)
                                    )
                                )
                            )
                            .border(
                                width = if (isDragging) 1.6.dp else 1.2.dp,
                                color = ChampagneGold,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.WbSunny,
                            contentDescription = "Exposure Brightness Slider",
                            tint = ChampagneGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    }
                }

                // Live EV Value Readout Badge beside the slider
                val evDisplayFloat = continuousFloat * (if (exposureStep > 0f) exposureStep else 0.5f)
                val showBadge = isDragging || exposureIndex != 0 || abs(evDisplayFloat) >= 0.05f
                AnimatedVisibility(
                    visible = showBadge,
                    enter = fadeIn(tween(140)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            val badgeOffsetX = if (isNearRightEdge) {
                                hitExtraPerSidePx.roundToInt() - with(density) { 54.dp.roundToPx() }
                            } else {
                                (hitExtraPerSidePx + sliderWidthPx).roundToInt() + with(density) { 8.dp.roundToPx() }
                            }
                            val badgeY = (sunTopYPx + (handleSizePx - with(density) { 22.dp.toPx() }) / 2f)
                                .roundToInt()
                            IntOffset(x = badgeOffsetX, y = badgeY)
                        }
                ) {
                    val formattedEv = when {
                        abs(evDisplayFloat) < 0.05f -> "0.0"
                        evDisplayFloat > 0f -> "+${String.format(Locale.US, "%.1f", evDisplayFloat)}"
                        else -> String.format(Locale.US, "%.1f", evDisplayFloat)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF111216).copy(alpha = 0.84f))
                            .border(
                                width = 0.8.dp,
                                color = ChampagneGold.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = formattedEv,
                            color = StuDOWhite,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
