package com.example.ui.components

import android.graphics.Bitmap
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldGlow
import com.example.ui.theme.GlassChannelDark
import com.example.ui.theme.GlassCoolBlueSpecular
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.GlassObsidianTop
import com.example.ui.theme.GlassWarmAmberSpecular
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassBorderBottom
import com.example.ui.theme.LiquidGlassBorderTop
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlin.math.roundToInt

/**
 * CompositionLocal so deeply nested Liquid Glass controls respect the user's Haptic Feedback toggle.
 */
val LocalStuDOHapticsEnabled = compositionLocalOf { true }

/**
 * Holds a tiny pre-blurred live camera backdrop frame for real-time frosted glass HUD surfaces.
 * Reading these Compose state fields inside `drawBehind` invalidates only the draw phase of compact
 * HUD elements (zero recompositions, zero blur on the center viewfinder).
 */
@Stable
class LiveGlassBackdropHolder {
    var imageBitmap: ImageBitmap? by mutableStateOf(null)
    var rootWidthPx: Float by mutableFloatStateOf(0f)
    var rootHeightPx: Float by mutableFloatStateOf(0f)
}

val LocalLiveGlassBackdrop = compositionLocalOf<LiveGlassBackdropHolder?> { null }

internal fun DrawScope.drawLiveGlassBackdrop(
    backdropHolder: LiveGlassBackdropHolder?,
    offsetInRoot: Offset
) {
    val img = backdropHolder?.imageBitmap ?: return
    val rootW = backdropHolder.rootWidthPx.takeIf { it > 1f } ?: return
    val rootH = backdropHolder.rootHeightPx.takeIf { it > 1f } ?: return
    val imgW = img.width.toFloat().coerceAtLeast(1f)
    val imgH = img.height.toFloat().coerceAtLeast(1f)
    val scale = maxOf(rootW / imgW, rootH / imgH)
    val drawnW = (imgW * scale).roundToInt().coerceAtLeast(1)
    val drawnH = (imgH * scale).roundToInt().coerceAtLeast(1)
    val dstX = ((rootW - drawnW) * 0.5f - offsetInRoot.x).roundToInt()
    val dstY = ((rootH - drawnH) * 0.5f - offsetInRoot.y).roundToInt()
    drawImage(
        image = img,
        dstOffset = IntOffset(dstX, dstY),
        dstSize = IntSize(drawnW, drawnH),
        alpha = 0.88f,
        filterQuality = FilterQuality.High
    )
}

/**
 * Lightweight, GPU-friendly Liquid Glass surface modifier (flagship Apple Liquid Glass aesthetic).
 * Renders real-time blurred live camera backdrop strictly clipped behind the compact HUD element,
 * semi-transparent dark glass (`rgba(28, 28, 32, 0.52)`), optional Champagne Gold inner radial glow
 * (`rgba(226, 177, 68, 0.20)`), and a 1dp top-to-bottom specular gradient border
 * (`rgba(255, 255, 255, 0.28)` -> `rgba(255, 255, 255, 0.05)`).
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(22.dp),
    cornerRadius: Dp = 22.dp,
    topColor: Color = LiquidGlassSurfaceFill,
    bottomColor: Color = GlassObsidianBottom.copy(alpha = 0.54f),
    borderWidth: Dp = 1.dp,
    coolHighlightAlpha: Float = 0.28f,
    warmHighlightAlpha: Float = 0.05f,
    specularSheenAlpha: Float = 0.12f,
    internalShadowAlpha: Float = 0.18f,
    activeGlowColor: Color? = null,
    borderBoost: Float = 0f,
    enableLiveBackdropBlur: Boolean = true
): Modifier = composed {
    val backdropHolder = if (enableLiveBackdropBlur) LocalLiveGlassBackdrop.current else null
    var offsetInRoot by remember { mutableStateOf(Offset.Zero) }

    this
        .clip(shape)
        .onGloballyPositioned { coords ->
            if (backdropHolder != null) {
                val pos = coords.positionInRoot()
                if (pos != offsetInRoot) {
                    offsetInRoot = pos
                }
            }
        }
        .drawWithCache {
            val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            val cr = CornerRadius(radiusPx, radiusPx)
            val strokePx = borderWidth.toPx()
            val insetStrokePx = (strokePx * 0.72f).coerceAtLeast(0.6.dp.toPx().coerceAtLeast(0.6f))

            val bodyBrush = Brush.verticalGradient(
                colors = listOf(topColor, bottomColor),
                startY = 0f,
                endY = size.height
            )

            val glowBrush = activeGlowColor?.let { glow ->
                Brush.radialGradient(
                    colors = listOf(
                        glow.copy(alpha = 0.20f),
                        glow.copy(alpha = 0.07f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = maxOf(size.width, size.height) * 0.70f
                )
            }

            // Subtle optical refraction sheen from upper-left
            val sheenBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = specularSheenAlpha),
                    0.35f to Color.White.copy(alpha = specularSheenAlpha * 0.25f),
                    0.70f to Color.Transparent,
                    1.0f to GlassWarmAmberSpecular.copy(alpha = specularSheenAlpha * 0.16f)
                ),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )

            val internalDepthBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = internalShadowAlpha)
                ),
                startY = 0f,
                endY = size.height
            )

            // 1dp top-to-bottom specular linear gradient border (0.28 -> 0.05)
            val topBorderAlpha = (coolHighlightAlpha + borderBoost).coerceIn(0f, 0.72f)
            val bottomBorderAlpha = (warmHighlightAlpha + borderBoost * 0.45f).coerceIn(0f, 0.42f)
            val specularBorderBrush = if (activeGlowColor != null) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to activeGlowColor.copy(alpha = (0.58f + borderBoost).coerceIn(0f, 0.88f)),
                        0.45f to Color.White.copy(alpha = 0.24f),
                        1.0f to activeGlowColor.copy(alpha = 0.18f)
                    ),
                    startY = 0f,
                    endY = size.height
                )
            } else {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = topBorderAlpha),
                        0.50f to Color.White.copy(alpha = (topBorderAlpha + bottomBorderAlpha) * 0.42f),
                        1.0f to Color.White.copy(alpha = bottomBorderAlpha)
                    ),
                    startY = 0f,
                    endY = size.height
                )
            }

            val innerTopRimBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = specularSheenAlpha * 0.72f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = size.height * 0.34f
            )

            onDrawBehind {
                if (enableLiveBackdropBlur) {
                    drawLiveGlassBackdrop(backdropHolder, offsetInRoot)
                }
                drawRoundRect(brush = bodyBrush, cornerRadius = cr)
                if (glowBrush != null) {
                    drawRoundRect(brush = glowBrush, cornerRadius = cr)
                }
                drawRoundRect(brush = sheenBrush, cornerRadius = cr)
                drawRoundRect(brush = internalDepthBrush, cornerRadius = cr)

                drawRoundRect(
                    brush = innerTopRimBrush,
                    topLeft = Offset(strokePx, strokePx),
                    size = Size(
                        (size.width - strokePx * 2f).coerceAtLeast(0f),
                        (size.height - strokePx * 2f).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(
                        (radiusPx - strokePx).coerceAtLeast(0f),
                        (radiusPx - strokePx).coerceAtLeast(0f)
                    ),
                    style = Stroke(width = insetStrokePx)
                )

                drawRoundRect(
                    brush = specularBorderBrush,
                    topLeft = Offset(strokePx / 2f, strokePx / 2f),
                    size = Size(
                        (size.width - strokePx).coerceAtLeast(0f),
                        (size.height - strokePx).coerceAtLeast(0f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = strokePx)
                )
            }
        }
}

/**
 * Recessed carved optical glass channel with real-time blurred backdrop and realistic inner shadow
 * so active glass pills appear elevated inside a dark translucent track (`rgba(28, 28, 32, 0.52)`).
 */
fun Modifier.liquidGlassRecessedTrack(
    shape: Shape = RoundedCornerShape(22.dp),
    cornerRadius: Dp = 22.dp,
    coolHighlightAlpha: Float = 0.28f,
    warmHighlightAlpha: Float = 0.05f,
    enableLiveBackdropBlur: Boolean = true
): Modifier = composed {
    val backdropHolder = if (enableLiveBackdropBlur) LocalLiveGlassBackdrop.current else null
    var offsetInRoot by remember { mutableStateOf(Offset.Zero) }

    this
        .clip(shape)
        .onGloballyPositioned { coords ->
            if (backdropHolder != null) {
                val pos = coords.positionInRoot()
                if (pos != offsetInRoot) {
                    offsetInRoot = pos
                }
            }
        }
        .drawWithCache {
            val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            val cr = CornerRadius(radiusPx, radiusPx)
            val strokePx = 1.dp.toPx()
            val innerShadowPx = 2.dp.toPx()

            val trackFill = Brush.verticalGradient(
                colors = listOf(
                    LiquidGlassSurfaceFill,
                    GlassObsidianBottom.copy(alpha = 0.56f)
                ),
                startY = 0f,
                endY = size.height
            )

            val recessedTopShadow = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black.copy(alpha = 0.28f),
                    0.45f to Color.Black.copy(alpha = 0.10f),
                    1.0f to Color.White.copy(alpha = 0.03f)
                ),
                startY = 0f,
                endY = size.height
            )

            val specularRim = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = coolHighlightAlpha),
                    0.55f to Color.White.copy(alpha = 0.12f),
                    1.0f to Color.White.copy(alpha = warmHighlightAlpha)
                ),
                startY = 0f,
                endY = size.height
            )

            onDrawBehind {
                if (enableLiveBackdropBlur) {
                    drawLiveGlassBackdrop(backdropHolder, offsetInRoot)
                }
                drawRoundRect(brush = trackFill, cornerRadius = cr)
                drawRoundRect(brush = recessedTopShadow, cornerRadius = cr)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.22f),
                    topLeft = Offset(innerShadowPx * 0.5f, innerShadowPx * 0.5f),
                    size = Size(
                        (size.width - innerShadowPx).coerceAtLeast(0f),
                        (size.height - innerShadowPx).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(
                        (radiusPx - innerShadowPx * 0.5f).coerceAtLeast(0f),
                        (radiusPx - innerShadowPx * 0.5f).coerceAtLeast(0f)
                    ),
                    style = Stroke(width = innerShadowPx)
                )
                drawRoundRect(
                    brush = specularRim,
                    topLeft = Offset(strokePx / 2f, strokePx / 2f),
                    size = Size(
                        (size.width - strokePx).coerceAtLeast(0f),
                        (size.height - strokePx).coerceAtLeast(0f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = strokePx)
                )
            }
        }
}

/**
 * Consistent lightweight inner glass chip modifier for control pills inside capsules and drawers.
 * Renders soft radial inner glow (`rgba(226, 177, 68, 0.20)` for Champagne Gold) on active chips
 * and a 1dp top-to-bottom specular border (`0.28f` -> `0.06f`).
 */
fun Modifier.liquidGlassChipSurface(
    shape: Shape = RoundedCornerShape(14.dp),
    cornerRadius: Dp = 14.dp,
    isActive: Boolean = false,
    isEnabled: Boolean = true,
    accentColor: Color = ChampagneGold,
    inactiveTopAlpha: Float = 0.52f,
    inactiveBottomAlpha: Float = 0.56f,
    activeFillAlpha: Float = 0.20f,
    borderBoost: Float = 0f
): Modifier = this
    .clip(shape)
    .drawWithCache {
        val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
        val cr = CornerRadius(radiusPx, radiusPx)
        val strokePx = 1.dp.toPx()

        val fillBrush = if (!isEnabled) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.04f),
                    Color.Black.copy(alpha = 0.16f)
                ),
                startY = 0f,
                endY = size.height
            )
        } else if (isActive) {
            Brush.verticalGradient(
                colors = listOf(
                    LiquidGlassSurfaceFill,
                    GlassObsidianBottom.copy(alpha = 0.58f)
                ),
                startY = 0f,
                endY = size.height
            )
        } else {
            val topBase = if (inactiveTopAlpha <= 0.2f) {
                Color.White.copy(alpha = inactiveTopAlpha)
            } else {
                Color(0xFF1C1C20).copy(alpha = inactiveTopAlpha)
            }
            val bottomBase = if (inactiveBottomAlpha <= 0.35f) {
                Color.Black.copy(alpha = inactiveBottomAlpha)
            } else {
                Color(0xFF141418).copy(alpha = inactiveBottomAlpha)
            }
            Brush.verticalGradient(
                colors = listOf(topBase, bottomBase),
                startY = 0f,
                endY = size.height
            )
        }

        val activeRadialGlow = if (isActive && isEnabled) {
            Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = activeFillAlpha),
                    accentColor.copy(alpha = activeFillAlpha * 0.32f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.5f, size.height * 0.5f),
                radius = maxOf(size.width, size.height) * 0.72f
            )
        } else {
            null
        }

        val innerTopHighlight = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = if (!isEnabled) 0.04f else if (isActive) 0.18f else 0.10f),
                Color.Transparent
            ),
            startY = 0f,
            endY = size.height * 0.45f
        )

        val borderBrush = if (!isEnabled) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.08f),
                    Color.White.copy(alpha = 0.03f)
                )
            )
        } else if (isActive) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to accentColor.copy(alpha = (0.70f + borderBoost).coerceIn(0f, 0.95f)),
                    0.5f to Color.White.copy(alpha = 0.24f),
                    1.0f to accentColor.copy(alpha = 0.26f)
                ),
                startY = 0f,
                endY = size.height
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to LiquidGlassBorderTop.copy(alpha = (0.28f + borderBoost).coerceIn(0f, 0.70f)),
                    1.0f to LiquidGlassBorderBottom.copy(alpha = (0.05f + borderBoost * 0.4f).coerceIn(0f, 0.38f))
                ),
                startY = 0f,
                endY = size.height
            )
        }

        onDrawBehind {
            drawRoundRect(brush = fillBrush, cornerRadius = cr)
            if (activeRadialGlow != null) {
                drawRoundRect(brush = activeRadialGlow, cornerRadius = cr)
            }
            drawRoundRect(brush = innerTopHighlight, cornerRadius = cr)
            drawRoundRect(
                brush = borderBrush,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f)
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx)
            )
        }
    }

/**
 * Tactile spring scale-down (`0.94f`) + subtle border brightness boost + `CLOCK_TICK` haptic on click.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.liquidTactileClickable(
    enabled: Boolean = true,
    role: Role? = null,
    pressScale: Float = 0.94f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressScale else 1.0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
        label = "liquid_tactile_scale"
    )
    val pressHighlightAlpha by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.14f else 0f,
        animationSpec = tween(durationMillis = 100),
        label = "liquid_tactile_highlight"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithCache {
            onDrawWithContent {
                drawContent()
                if (pressHighlightAlpha > 0.005f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = pressHighlightAlpha),
                        cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }
        }
        .let { mod ->
            if (onLongClick != null) {
                mod.combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = role,
                    onLongClick = onLongClick
                ) {
                    haptic.tick()
                    onClick()
                }
            } else {
                mod.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = role
                ) {
                    haptic.tick()
                    onClick()
                }
            }
        }
}

/**
 * Sliding Liquid Pill Segmented Control:
 * Animates a translucent Champagne-glowing glass pill smoothly across the track using damped spring
 * physics (`dampingRatio = 0.72f`, `stiffness = 380f`) with subtle horizontal liquid-mercury stretch.
 */
@Composable
fun <T> SlidingLiquidPillSelector(
    options: List<T>,
    selectedOption: T,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    useMonospace: Boolean = false,
    accentColor: Color = ChampagneGold,
    fontSize: TextUnit = 11.sp,
    trackCornerRadius: Dp = 20.dp,
    pillHeight: Dp = 34.dp,
    itemTagProvider: ((T) -> String)? = null,
    onReselectSelected: ((T) -> Unit)? = null
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val density = LocalDensity.current

    val itemBounds = remember(options) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val selectedIndex = options.indexOf(selectedOption).coerceAtLeast(0)
    var previousIndex by remember(options) { mutableStateOf(selectedIndex) }
    var lastDirection by remember(options) { mutableFloatStateOf(1f) }

    if (previousIndex != selectedIndex) {
        lastDirection = if (selectedIndex >= previousIndex) 1f else -1f
        previousIndex = selectedIndex
    }

    val targetBounds = itemBounds[selectedIndex]
    val targetStart = targetBounds?.first ?: 0f
    val targetWidth = targetBounds?.second ?: 0f
    val targetEnd = targetStart + targetWidth

    // Damped spring physics (dampingRatio = 0.72f, stiffness = 380f) with subtle liquid-mercury stretch
    val movingRight = lastDirection >= 0f
    val animatedStart by animateFloatAsState(
        targetValue = targetStart,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = if (movingRight) 300f else 380f
        ),
        label = "sliding_pill_start"
    )
    val animatedEnd by animateFloatAsState(
        targetValue = targetEnd,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = if (movingRight) 380f else 300f
        ),
        label = "sliding_pill_end"
    )

    val trackShape = RoundedCornerShape(trackCornerRadius)
    val pillCorner = (trackCornerRadius - 4.dp).coerceAtLeast(12.dp)
    val pillShape = RoundedCornerShape(pillCorner)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassRecessedTrack(
                shape = trackShape,
                cornerRadius = trackCornerRadius,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f
            )
            .padding(4.dp)
    ) {
        // Sliding liquid mercury pill layer
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val left = minOf(animatedStart, animatedEnd)
                    val right = maxOf(animatedStart, animatedEnd)
                    val width = (right - left).coerceAtLeast(0f)
                    if (width <= 1f || targetWidth <= 1f) return@drawBehind
                    val stretchRatio = ((width - targetWidth) / targetWidth).coerceIn(0f, 1f)
                    if (stretchRatio > 0.04f) {
                        val trailBrush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                accentColor.copy(alpha = 0.16f * stretchRatio),
                                Color.Transparent
                            ),
                            startX = left,
                            endX = right
                        )
                        drawRoundRect(
                            brush = trailBrush,
                            topLeft = Offset(left, 0f),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(pillCorner.toPx(), pillCorner.toPx())
                        )
                    }
                }
        ) {
            if (targetWidth > 1f) {
                val leftPx = minOf(animatedStart, animatedEnd)
                val widthPx = (maxOf(animatedStart, animatedEnd) - leftPx).coerceAtLeast(targetWidth * 0.75f)
                val widthDp = with(density) { widthPx.toDp() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(leftPx.roundToInt(), 0) }
                        .width(widthDp)
                        .height(pillHeight)
                        .liquidGlassSurface(
                            shape = pillShape,
                            cornerRadius = pillCorner,
                            topColor = LiquidGlassSurfaceFill,
                            bottomColor = GlassObsidianBottom.copy(alpha = 0.56f),
                            borderWidth = 1.dp,
                            coolHighlightAlpha = 0.36f,
                            warmHighlightAlpha = 0.08f,
                            specularSheenAlpha = 0.18f,
                            internalShadowAlpha = 0.16f,
                            activeGlowColor = accentColor,
                            enableLiveBackdropBlur = false
                        )
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = when {
                        !enabled -> StuDOSilverMuted.copy(alpha = 0.45f)
                        isSelected -> accentColor
                        else -> StuDOWhite.copy(alpha = 0.82f)
                    },
                    animationSpec = tween(160),
                    label = "sliding_pill_text_$index"
                )
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    targetValue = if (isPressed && enabled) 0.96f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                    label = "sliding_item_scale_$index"
                )

                val itemTag = itemTagProvider?.invoke(option)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(pillHeight)
                        .onGloballyPositioned { coords ->
                            itemBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                        }
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .clip(pillShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = enabled,
                            role = Role.RadioButton
                        ) {
                            haptic.tick()
                            if (isSelected && onReselectSelected != null) {
                                onReselectSelected(option)
                            } else {
                                onSelect(option)
                            }
                        }
                        .semantics { selected = isSelected }
                        .let { mod -> if (itemTag != null) mod.testTag(itemTag) else mod }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelProvider(option),
                        color = textColor,
                        fontFamily = if (useMonospace) JetBrainsMonoFontFamily else PlusJakartaSansFontFamily,
                        fontSize = fontSize,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Fast, CPU-efficient multi-pass box blur approximating Gaussian blur for 1/8th-res static
 * viewfinder snapshots. Runs once off the main thread when Settings opens (zero per-frame shader lag).
 */
fun blurSnapshotBitmap(source: Bitmap, radius: Int = 14): Bitmap {
    val w = source.width.coerceAtLeast(1)
    val h = source.height.coerceAtLeast(1)
    val copy = if (source.config == Bitmap.Config.ARGB_8888 && !source.isRecycled) {
        source.copy(Bitmap.Config.ARGB_8888, true)
    } else {
        Bitmap.createScaledBitmap(source, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
    }
    if (radius < 1 || w < 3 || h < 3) return copy

    val r = radius.coerceIn(1, minOf(w, h) / 2)
    val pixels = IntArray(w * h)
    val temp = IntArray(w * h)
    copy.getPixels(pixels, 0, w, 0, 0, w, h)

    val window = r * 2 + 1
    // 2 passes give a silky Gaussian-like backdrop blur on 1/8th-scale frames in ~1-2ms
    repeat(2) {
        // Horizontal pass
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (dx in -r..r) {
                val px = pixels[rowOffset + dx.coerceIn(0, w - 1)]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (x in 0 until w) {
                temp[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outIdx = (x - r).coerceIn(0, w - 1)
                val inIdx = (x + r + 1).coerceIn(0, w - 1)
                val outPx = pixels[rowOffset + outIdx]
                val inPx = pixels[rowOffset + inIdx]
                rSum += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                gSum += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (dy in -r..r) {
                val px = temp[dy.coerceIn(0, h - 1) * w + x]
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (y in 0 until h) {
                pixels[y * w + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outY = (y - r).coerceIn(0, h - 1)
                val inY = (y + r + 1).coerceIn(0, h - 1)
                val outPx = temp[outY * w + x]
                val inPx = temp[inY * w + x]
                rSum += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                gSum += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }

    copy.setPixels(pixels, 0, w, 0, 0, w, h)
    return copy
}

/**
 * Computes recording tint colors smoothly for the left brand/timer capsule.
 */
object LiquidGlassTints {
    val recordingTop = Color(0xFF521310).copy(alpha = 0.68f)
    val recordingBottom = Color(0xFF240807).copy(alpha = 0.76f)
    val recordingBorderCool = StuDORed.copy(alpha = 0.72f)

    val pausedTop = Color(0xFF5A3B0E).copy(alpha = 0.68f)
    val pausedBottom = Color(0xFF231605).copy(alpha = 0.76f)
    val pausedBorderCool = StuDOAmber.copy(alpha = 0.65f)
}

/**
 * Crisp, Android-native haptic performer that respects user haptic settings and gracefully no-ops
 * when unavailable. Avoids frame-by-frame vibration.
 */
class StuDOHapticPerformer(
    private val view: View,
    private val composeHaptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    private val enabled: Boolean
) {
    fun tick() {
        if (!enabled) return
        try {
            val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                HapticFeedbackConstants.CLOCK_TICK
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            if (!view.performHapticFeedback(constant)) {
                composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        } catch (_: Throwable) {
            try {
                composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            } catch (_: Throwable) {}
        }
    }

    fun contextClick() {
        if (!enabled) return
        try {
            val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                HapticFeedbackConstants.CONTEXT_CLICK
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            if (!view.performHapticFeedback(constant)) {
                composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        } catch (_: Throwable) {
            try {
                composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } catch (_: Throwable) {}
        }
    }

    fun confirm() {
        if (!enabled) return
        try {
            val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                HapticFeedbackConstants.CONTEXT_CLICK
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            if (!view.performHapticFeedback(constant)) {
                composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        } catch (_: Throwable) {
            try {
                composeHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } catch (_: Throwable) {}
        }
    }
}

@Composable
fun rememberStuDOHaptic(enabled: Boolean): StuDOHapticPerformer {
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    return remember(view, composeHaptic, enabled) {
        StuDOHapticPerformer(view, composeHaptic, enabled)
    }
}

@androidx.compose.runtime.Immutable
data class LiquidGlassVisualTier(
    val isLowEndDevice: Boolean
)

@Composable
fun rememberLiquidGlassVisualTier(): LiquidGlassVisualTier {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isLowRam = try {
            am?.isLowRamDevice == true
        } catch (_: Throwable) {
            false
        }
        val isLowEnd = isLowRam || Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        LiquidGlassVisualTier(isLowEndDevice = isLowEnd)
    }
}

fun Modifier.adaptiveLiquidGlassPanel(
    visualTier: LiquidGlassVisualTier,
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: Dp = 24.dp,
    topColor: Color = GlassObsidianTop.copy(alpha = 0.78f),
    bottomColor: Color = GlassObsidianBottom.copy(alpha = 0.90f),
    borderWidth: Dp = 1.dp,
    coolHighlightAlpha: Float = 0.28f,
    warmHighlightAlpha: Float = 0.06f,
    specularSheenAlpha: Float = 0.12f
): Modifier {
    return if (visualTier.isLowEndDevice) {
        this
            .clip(shape)
            .background(bottomColor)
            .border(borderWidth, Color.White.copy(alpha = 0.18f), shape)
    } else {
        this.liquidGlassSurface(
            shape = shape,
            cornerRadius = cornerRadius,
            topColor = topColor,
            bottomColor = bottomColor,
            borderWidth = borderWidth,
            coolHighlightAlpha = coolHighlightAlpha,
            warmHighlightAlpha = warmHighlightAlpha,
            specularSheenAlpha = specularSheenAlpha
        )
    }
}
