package com.example.editor

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.LocalStuDOHapticsEnabled
import com.example.ui.components.liquidGlassChipSurface
import com.example.ui.components.liquidGlassRecessedTrack
import com.example.ui.components.rememberStuDOHaptic
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOFocusYellow
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Streamlined Lightroom-class Tune panel featuring:
 * - Category filter chips (All, Light, Color, Detail, Effects, Curves)
 * - Direct precision hairline Liquid Glass sliders for the filtered category
 * - Double-tap slider or tap numeric value pill to smoothly reset to 0
 */
@Composable
fun TuneEditorPanel(
    adjustments: PhotoAdjustmentState,
    selectedTool: AdjustmentTool,
    isExpandedHeight: Boolean,
    onSelectTool: (AdjustmentTool) -> Unit,
    onPreviewAdjustments: (PhotoAdjustmentState) -> Unit,
    onCommitAdjustments: (PhotoAdjustmentState) -> Unit,
    onResetSingleTool: (AdjustmentTool) -> Unit,
    modifier: Modifier = Modifier,
    selectedCategory: AdjustmentCategory = AdjustmentCategory.ALL,
    onSelectCategory: ((AdjustmentCategory) -> Unit)? = null,
    onUpdateToneCurve: (ToneCurveState, Boolean) -> Unit = { curve, commit ->
        val updated = adjustments.copy(toneCurve = curve)
        onPreviewAdjustments(updated)
        if (commit) onCommitAdjustments(updated)
    },
    onResetToneCurve: () -> Unit = {}
) {
    var internalCategory by remember { mutableStateOf(selectedCategory) }
    val activeCategory = if (onSelectCategory != null) selectedCategory else internalCategory
    val setCategory: (AdjustmentCategory) -> Unit = { cat ->
        internalCategory = cat
        onSelectCategory?.invoke(cat)
    }

    val filteredTools = remember(activeCategory) {
        when (activeCategory) {
            AdjustmentCategory.ALL -> AdjustmentTool.entries
            AdjustmentCategory.CURVES -> emptyList()
            else -> AdjustmentTool.entries.filter { it.category == activeCategory }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Category Filter Strip (All, Light, Color, Detail, Effects, Curves)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AdjustmentCategory.entries.forEach { cat ->
                val isActive = cat == activeCategory
                val hasModifiedInCat = when (cat) {
                    AdjustmentCategory.ALL -> !adjustments.isDefault()
                    AdjustmentCategory.CURVES -> !adjustments.toneCurve.isDefault()
                    else -> AdjustmentTool.entries.any {
                        it.category == cat && abs(adjustments.getValue(it) - it.defaultVal) > 0.004f
                    }
                }
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = isActive,
                            accentColor = ChampagneGold
                        )
                        .clickable {
                            setCategory(cat)
                            val nextFirst = AdjustmentTool.entries.firstOrNull {
                                cat == AdjustmentCategory.ALL || it.category == cat
                            }
                            if (nextFirst != null && selectedTool.category != cat &&
                                cat != AdjustmentCategory.ALL && cat != AdjustmentCategory.CURVES
                            ) {
                                onSelectTool(nextFirst)
                            }
                        }
                        .padding(horizontal = 11.dp)
                        .testTag("tune_category_${cat.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = cat.title,
                        color = if (isActive) ChampagneGold else StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 11.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                    )
                    if (hasModifiedInCat) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(ChampagneGold)
                        )
                    }
                }
            }
        }

        if (activeCategory == AdjustmentCategory.CURVES) {
            val isCurveModified = !adjustments.toneCurve.isDefault()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassRecessedTrack(shape = RoundedCornerShape(16.dp), cornerRadius = 16.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("tune_curves_summary_card"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ShowChart,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "TONE CURVE OVERLAY ACTIVE",
                            color = ChampagneGold,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "Drag nodes over the photo · Double-tap a node to delete",
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }

                if (isCurveModified) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ChampagneGold.copy(alpha = 0.16f))
                            .border(0.8.dp, ChampagneGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable { onResetToneCurve() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                            .testTag("tune_curves_inline_reset"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset Tone Curve",
                            tint = ChampagneGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Reset",
                            color = ChampagneGold,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
            // 2. Direct Precision Hairline Liquid Glass Sliders (no redundant hero slider / carousel)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "FINE-TUNE OVERVIEW (${activeCategory.title.uppercase()})",
                        color = StuDOSilverMuted,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp
                    )
                    Text(
                        text = "Double-tap slider or tap value to reset",
                        color = StuDOSilverMuted.copy(alpha = 0.6f),
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 9.5.sp
                    )
                }

                filteredTools.forEach { tool ->
                    val toolVal = adjustments.getValue(tool)
                    PrecisionHairlineSliderRow(
                        tool = tool,
                        value = toolVal,
                        isSelected = tool == selectedTool,
                        onSelectTool = { onSelectTool(tool) },
                        onValuePreview = { v ->
                            onSelectTool(tool)
                            onPreviewAdjustments(adjustments.withValue(tool, v))
                        },
                        onValueCommit = {
                            onCommitAdjustments(adjustments)
                        },
                        onResetTool = { onResetSingleTool(tool) }
                    )
                }
            }
        }
    }
}

/**
 * Precision 3dp frosted glass hairline slider row with tick marks, bidirectional #E2B144 fill
 * from center zero (or left zero), 20dp Liquid Glass thumb, CLOCK_TICK haptics, and
 * double-tap / value-pill tap to smoothly reset to 0.
 */
@Composable
private fun PrecisionHairlineSliderRow(
    tool: AdjustmentTool,
    value: Float,
    isSelected: Boolean,
    onSelectTool: () -> Unit,
    onValuePreview: (Float) -> Unit,
    onValueCommit: () -> Unit,
    onResetTool: () -> Unit
) {
    val dirty = abs(value - tool.defaultVal) > 0.004f
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    var isDragging by remember { mutableStateOf(false) }
    val displayValue by animateFloatAsState(
        targetValue = value,
        animationSpec = tween(durationMillis = if (isDragging) 0 else 180),
        label = "slider_reset_smooth_${tool.name}"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isSelected || isDragging) Color(0x901C1C22) else Color(0x55141418)
            )
            .border(
                width = 0.8.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        if (isSelected) ChampagneGold.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.03f)
                    )
                ),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onSelectTool() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = tool.icon,
                contentDescription = null,
                tint = if (dirty || isSelected) ChampagneGold else StuDOSilverMuted,
                modifier = Modifier.size(15.dp)
            )

            Text(
                text = tool.title,
                color = if (dirty) ChampagneGold else StuDOSilver,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 11.sp,
                fontWeight = if (dirty || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.width(68.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        PrecisionHairlineLiquidSlider(
            value = displayValue,
            rawValue = value,
            minVal = tool.minVal,
            maxVal = tool.maxVal,
            defaultVal = tool.defaultVal,
            contentLabel = tool.title,
            isModified = dirty,
            onDragActiveChange = { isDragging = it },
            onValueChange = onValuePreview,
            onValueCommit = onValueCommit,
            onDoubleTapReset = {
                haptic.tick()
                onResetTool()
            },
            modifier = Modifier
                .weight(1f)
                .testTag("tune_slider_${tool.name.lowercase()}")
        )

        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 58.dp, minHeight = 32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    if (dirty) ChampagneGold.copy(alpha = 0.16f)
                    else Color.White.copy(alpha = 0.06f)
                )
                .border(
                    width = 0.6.dp,
                    color = if (dirty) ChampagneGold.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(9.dp)
                )
                .clickable {
                    haptic.tick()
                    onResetTool()
                }
                .padding(horizontal = 7.dp, vertical = 4.dp)
                .testTag("tune_value_${tool.name.lowercase()}"),
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = tool.formatValue(displayValue),
                color = if (dirty) ChampagneGold else StuDOSilverMuted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = if (dirty) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/**
 * Custom 3dp frosted glass hairline slider with tick marks, bidirectional #E2B144 fill from zero,
 * 20dp circular Liquid Glass thumb, CLOCK_TICK haptics, double-tap reset, and SetProgress semantics.
 */
@Composable
fun PrecisionHairlineLiquidSlider(
    value: Float,
    rawValue: Float,
    minVal: Float,
    maxVal: Float,
    defaultVal: Float,
    contentLabel: String,
    isModified: Boolean,
    onDragActiveChange: (Boolean) -> Unit,
    onValueChange: (Float) -> Unit,
    onValueCommit: () -> Unit,
    onDoubleTapReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnCommit by rememberUpdatedState(onValueCommit)
    val latestOnReset by rememberUpdatedState(onDoubleTapReset)
    val latestOnDragActive by rememberUpdatedState(onDragActiveChange)

    var trackWidthPx by remember { mutableIntStateOf(1) }
    var lastHapticBucket by remember { mutableIntStateOf(Int.MIN_VALUE) }
    val span = (maxVal - minVal).coerceAtLeast(1e-4f)
    val isBipolar = minVal < 0f && maxVal > 0f
    val zeroNorm = ((defaultVal - minVal) / span).coerceIn(0f, 1f)

    fun xToValue(xPx: Float, widthPx: Float): Float {
        val norm = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val raw = minVal + norm * span
        // Subtle zero detent when sweeping across 0 for bipolar tools
        return if (isBipolar && abs(raw - defaultVal) < span * 0.014f) {
            defaultVal
        } else {
            raw.coerceIn(minVal, maxVal)
        }
    }

    fun emitStepHaptic(newVal: Float) {
        val bucket = ((newVal - minVal) / span * 24f).roundToInt()
        if (bucket != lastHapticBucket) {
            if (lastHapticBucket != Int.MIN_VALUE) {
                haptic.tick()
            }
            lastHapticBucket = bucket
        }
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(rawValue.coerceIn(minVal, maxVal), minVal..maxVal)
                setProgress { target ->
                    val clamped = target.coerceIn(minVal, maxVal)
                    latestOnChange(clamped)
                    latestOnCommit()
                    true
                }
            }
            .pointerInput(minVal, maxVal, defaultVal) {
                detectTapGestures(
                    onDoubleTap = {
                        latestOnReset()
                    }
                )
            }
            .pointerInput(minVal, maxVal, defaultVal) {
                var currentX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        latestOnDragActive(true)
                        currentX = startOffset.x
                        lastHapticBucket = ((rawValue - minVal) / span * 24f).roundToInt()
                        val next = xToValue(currentX, trackWidthPx.toFloat())
                        emitStepHaptic(next)
                        latestOnChange(next)
                    },
                    onDragEnd = {
                        latestOnDragActive(false)
                        latestOnCommit()
                    },
                    onDragCancel = {
                        latestOnDragActive(false)
                        latestOnCommit()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        currentX += dragAmount
                        val next = xToValue(currentX, trackWidthPx.toFloat())
                        emitStepHaptic(next)
                        latestOnChange(next)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height * 0.5f
            val padPx = 10.dp.toPx()
            val usableW = (size.width - padPx * 2f).coerceAtLeast(1f)
            val leftX = padPx
            val rightX = padPx + usableW
            val trackHeightPx = 3.dp.toPx()
            val trackTop = cy - trackHeightPx * 0.5f

            val valNorm = ((value - minVal) / span).coerceIn(0f, 1f)
            val zeroX = leftX + zeroNorm * usableW
            val thumbX = leftX + valNorm * usableW

            // 1. Frosted 3dp hairline base track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.14f),
                topLeft = Offset(leftX, trackTop),
                size = Size(usableW, trackHeightPx),
                cornerRadius = CornerRadius(trackHeightPx * 0.5f, trackHeightPx * 0.5f)
            )
            // Subtle upper specular rim on track
            drawLine(
                color = Color.White.copy(alpha = 0.24f),
                start = Offset(leftX, trackTop + 0.5f),
                end = Offset(rightX, trackTop + 0.5f),
                strokeWidth = 0.7.dp.toPx()
            )

            // 2. Subtle precision tick marks (0, 25%, 50%, 75%, 100%)
            for (step in 0..4) {
                val frac = step / 4f
                val tx = leftX + frac * usableW
                val isCenterZero = isBipolar && step == 2
                val tickH = if (isCenterZero) 9.dp.toPx() else 5.dp.toPx()
                drawLine(
                    color = if (isCenterZero) Color.White.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.20f),
                    start = Offset(tx, cy - tickH * 0.5f),
                    end = Offset(tx, cy + tickH * 0.5f),
                    strokeWidth = if (isCenterZero) 1.3.dp.toPx() else 0.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 3. Bidirectional Champagne Gold (#E2B144) active fill from zero origin
            val fillStart = minOf(zeroX, thumbX)
            val fillEnd = maxOf(zeroX, thumbX)
            if (fillEnd - fillStart > 0.5f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            ChampagneGold.copy(alpha = 0.85f),
                            ChampagneGold
                        ),
                        startX = fillStart,
                        endX = fillEnd
                    ),
                    topLeft = Offset(fillStart, trackTop),
                    size = Size(fillEnd - fillStart, trackHeightPx),
                    cornerRadius = CornerRadius(trackHeightPx * 0.5f, trackHeightPx * 0.5f)
                )
            }

            // 4. 20dp circular Liquid Glass thumb with 1dp specular rim
            val thumbRadius = 10.dp.toPx()
            val thumbCenter = Offset(thumbX, cy)
            drawCircle(
                color = Color(0xEB18181E),
                radius = thumbRadius,
                center = thumbCenter
            )
            // Inner optical highlight core
            drawCircle(
                color = if (isModified) ChampagneGold else Color.White.copy(alpha = 0.85f),
                radius = 3.2.dp.toPx(),
                center = thumbCenter
            )
            // 1dp Specular glass rim
            drawCircle(
                brush = Brush.verticalGradient(
                    listOf(
                        if (isModified) ChampagneGold.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.70f),
                        if (isModified) ChampagneGold.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.18f)
                    ),
                    startY = cy - thumbRadius,
                    endY = cy + thumbRadius
                ),
                radius = thumbRadius - 0.5.dp.toPx(),
                center = thumbCenter,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

/**
 * Lightroom Mobile-inspired centered 1:1 square frosted Liquid Glass Tone Curve overlay
 * with ultra-transparent glass backdrop so underlying image tones remain clearly visible.
 */
@Composable
fun FloatingToneCurveOverlay(
    toneCurve: ToneCurveState,
    selectedChannel: ToneCurveChannel,
    histogramBins: List<Float>,
    onSelectChannel: (ToneCurveChannel) -> Unit,
    onUpdateCurve: (ToneCurveState, commitHistory: Boolean) -> Unit,
    onResetCurve: (ToneCurveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val hapticsEnabled = LocalStuDOHapticsEnabled.current
    val haptic = rememberStuDOHaptic(hapticsEnabled)

    val latestCurve by rememberUpdatedState(toneCurve)
    val latestChannel by rememberUpdatedState(selectedChannel)
    val latestOnUpdate by rememberUpdatedState(onUpdateCurve)

    Column(
        modifier = modifier
            .fillMaxSize()
            .aspectRatio(1f)
            .testTag("tone_curve_overlay")
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0x470F0F12)) // rgba(15, 15, 18, 0.28)
            .drawWithCache {
                val r = 22.dp.toPx()
                val stroke = 1.dp.toPx()
                val half = stroke * 0.5f
                val borderBrush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.42f),
                        ChampagneGold.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.14f)
                    )
                )
                onDrawWithContent {
                    drawContent()
                    drawRoundRect(
                        brush = borderBrush,
                        topLeft = Offset(half, half),
                        size = Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = stroke)
                    )
                }
            }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Color-coded channel selector pills (RGB Gold, R Crimson, G Emerald, B Cobalt) + Reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ToneCurveChannel.entries.forEach { ch ->
                    val isActive = ch == selectedChannel
                    val isDirty = !toneCurve.isChannelDefault(ch)
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(28.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (isActive) ch.accentColor.copy(alpha = 0.22f)
                                else Color(0x400F0F12)
                            )
                            .border(
                                width = if (isActive) 1.5.dp else 1.dp,
                                color = if (isActive) ch.accentColor else ch.accentColor.copy(alpha = 0.60f),
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable {
                                haptic.tick()
                                onSelectChannel(ch)
                            }
                            .padding(horizontal = 7.dp)
                            .testTag("curve_channel_${ch.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = ch.label,
                            color = if (isActive) ch.accentColor else Color.White.copy(alpha = 0.88f),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1
                        )
                        if (isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(ch.accentColor)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(28.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x400F0F12))
                    .border(0.9.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(9.dp))
                    .clickable {
                        haptic.tick()
                        onResetCurve(selectedChannel)
                    }
                    .padding(horizontal = 8.dp)
                    .testTag("curve_reset_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = "Reset Curve",
                    tint = ChampagneGold,
                    modifier = Modifier.size(12.5.dp)
                )
                Text(
                    text = "Reset",
                    color = ChampagneGold,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        // 4x4 Interactive Curve Plot + Live Luminance Histogram + Tonal Axis Labels Inside Bottom Edge
        val density = LocalDensity.current
        var lastTapMillis by remember { mutableLongStateOf(0L) }
        var lastTapNorm by remember { mutableStateOf(Offset.Unspecified) }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x1409090D))
                .pointerInput(selectedChannel) {
                    val hitRadiusPx = with(density) { 26.dp.toPx() }
                    val doubleTapRadiusPx = with(density) { 30.dp.toPx() }
                    val padPx = with(density) { 10.dp.toPx() }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()

                        val channel = latestChannel
                        val startCurve = latestCurve
                        val pts = startCurve.pointsFor(channel).toMutableList()
                        val w = (size.width - padPx * 2f).coerceAtLeast(1f)
                        val h = (size.height - padPx * 2f).coerceAtLeast(1f)

                        fun toScreen(pt: ToneCurvePoint): Offset {
                            return Offset(padPx + pt.x * w, padPx + (1f - pt.y) * h)
                        }

                        fun toNorm(pos: Offset): ToneCurvePoint {
                            val nx = ((pos.x - padPx) / w).coerceIn(0f, 1f)
                            val ny = (1f - ((pos.y - padPx) / h)).coerceIn(0f, 1f)
                            return ToneCurvePoint(nx, ny)
                        }

                        // Find nearest existing control point
                        var hitIndex = -1
                        var bestDist = Float.MAX_VALUE
                        for (i in pts.indices) {
                            val d = hypot(down.position.x - toScreen(pts[i]).x, down.position.y - toScreen(pts[i]).y)
                            if (d <= hitRadiusPx && d < bestDist) {
                                bestDist = d
                                hitIndex = i
                            }
                        }

                        // Double-tap on an interior point deletes it cleanly
                        val nowMs = System.currentTimeMillis()
                        val isDoubleTapOnPoint = hitIndex in 1 until (pts.size - 1) &&
                            lastTapNorm != Offset.Unspecified &&
                            (nowMs - lastTapMillis) <= 320L &&
                            hypot(down.position.x - lastTapNorm.x, down.position.y - lastTapNorm.y) <= doubleTapRadiusPx

                        if (isDoubleTapOnPoint) {
                            pts.removeAt(hitIndex)
                            haptic.tick()
                            latestOnUpdate(startCurve.withPoints(channel, pts), true)
                            lastTapMillis = 0L
                            lastTapNorm = Offset.Unspecified
                            do {
                                val ev = awaitPointerEvent()
                                ev.changes.forEach { it.consume() }
                            } while (ev.changes.any { it.pressed })
                            return@awaitEachGesture
                        }

                        // Single press/drag: either grab existing point or insert a new interior control point
                        val draggedIndex: Int
                        if (hitIndex >= 0) {
                            draggedIndex = hitIndex
                        } else if (pts.size < 12) {
                            val norm = toNorm(down.position)
                            val clampedX = norm.x.coerceIn(0.04f, 0.96f)
                            val nearExisting = pts.any { abs(it.x - clampedX) < 0.035f }
                            if (!nearExisting) {
                                val newPt = ToneCurvePoint(clampedX, norm.y)
                                val insertIdx = pts.indexOfFirst { it.x > clampedX }.let {
                                    if (it < 0) pts.size - 1 else it
                                }.coerceIn(1, pts.size - 1)
                                pts.add(insertIdx, newPt)
                                draggedIndex = insertIdx
                                haptic.tick()
                                latestOnUpdate(startCurve.withPoints(channel, pts), false)
                            } else {
                                draggedIndex = -1
                            }
                        } else {
                            draggedIndex = -1
                        }

                        var lastTickBucket = -1
                        var moved = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break
                                if (draggedIndex >= 0 && draggedIndex < pts.size) {
                                    if (change.positionChanged()) {
                                        moved = true
                                        change.consume()
                                        val norm = toNorm(change.position)
                                        val nextPt = when (draggedIndex) {
                                            0 -> ToneCurvePoint(0f, norm.y)
                                            pts.lastIndex -> ToneCurvePoint(1f, norm.y)
                                            else -> {
                                                val minX = (pts[draggedIndex - 1].x + 0.03f)
                                                val maxX = (pts[draggedIndex + 1].x - 0.03f)
                                                ToneCurvePoint(
                                                    x = norm.x.coerceIn(minX, maxX.coerceAtLeast(minX)),
                                                    y = norm.y
                                                )
                                            }
                                        }
                                        pts[draggedIndex] = nextPt
                                        val bucket = (nextPt.y * 20f).roundToInt() * 31 + (nextPt.x * 20f).roundToInt()
                                        if (bucket != lastTickBucket) {
                                            if (lastTickBucket != -1) haptic.tick()
                                            lastTickBucket = bucket
                                        }
                                        latestOnUpdate(startCurve.withPoints(channel, pts), false)
                                    }
                                }
                            }
                        } finally {
                            if (draggedIndex >= 0) {
                                latestOnUpdate(latestCurve, true)
                                if (!moved && hitIndex >= 0) {
                                    lastTapMillis = nowMs
                                    lastTapNorm = down.position
                                } else {
                                    lastTapMillis = 0L
                                }
                            }
                        }
                    }
                }
                .testTag("tone_curve_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 10.dp.toPx()
                val w = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = (size.height - pad * 2f).coerceAtLeast(1f)

                // 1. Live luminance histogram silhouette behind grid
                if (histogramBins.size >= 2) {
                    val histPath = Path().apply {
                        moveTo(pad, pad + h)
                        val binW = w / (histogramBins.size - 1).toFloat()
                        histogramBins.forEachIndexed { idx, normH ->
                            val x = pad + idx * binW
                            val y = pad + h - (normH.coerceIn(0f, 1f) * h * 0.78f)
                            lineTo(x, y)
                        }
                        lineTo(pad + w, pad + h)
                        close()
                    }
                    drawPath(
                        path = histPath,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.16f),
                                Color.White.copy(alpha = 0.03f)
                            ),
                            startY = pad,
                            endY = pad + h
                        )
                    )
                }

                // 2. 4x4 precision hairline grid
                for (step in 0..4) {
                    val f = step / 4f
                    val gx = pad + f * w
                    val gy = pad + f * h
                    val strokeColor = if (step == 0 || step == 4) {
                        Color.White.copy(alpha = 0.24f)
                    } else {
                        Color.White.copy(alpha = 0.14f)
                    }
                    drawLine(strokeColor, Offset(gx, pad), Offset(gx, pad + h), strokeWidth = 0.7.dp.toPx())
                    drawLine(strokeColor, Offset(pad, gy), Offset(pad + w, gy), strokeWidth = 0.7.dp.toPx())
                }

                // 3. Diagonal linear identity reference line
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(pad, pad + h),
                    end = Offset(pad + w, pad),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )

                // 4. Secondary modified curves drawn subtly underneath
                ToneCurveChannel.entries.forEach { ch ->
                    if (ch != selectedChannel && !toneCurve.isChannelDefault(ch)) {
                        val pts = toneCurve.pointsFor(ch)
                        val lut = ToneCurveState.buildChannelLut256(pts)
                        val path = Path()
                        for (i in 0..64) {
                            val idx = (i * 255) / 64
                            val xNorm = idx / 255f
                            val yNorm = lut[idx]
                            val px = pad + xNorm * w
                            val py = pad + (1f - yNorm) * h
                            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path = path,
                            color = ch.accentColor.copy(alpha = 0.42f),
                            style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                // 5. Active channel monotone cubic spline curve
                val activePts = toneCurve.pointsFor(selectedChannel)
                val activeLut = ToneCurveState.buildChannelLut256(activePts)
                val activePath = Path()
                for (i in 0..128) {
                    val idx = (i * 255) / 128
                    val xNorm = idx / 255f
                    val yNorm = activeLut[idx]
                    val px = pad + xNorm * w
                    val py = pad + (1f - yNorm) * h
                    if (i == 0) activePath.moveTo(px, py) else activePath.lineTo(px, py)
                }
                drawPath(
                    path = activePath,
                    color = selectedChannel.accentColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // 6. Control points (Liquid Glass nodes)
                activePts.forEach { pt ->
                    val center = Offset(pad + pt.x * w, pad + (1f - pt.y) * h)
                    drawCircle(
                        color = Color(0xCC121216),
                        radius = 6.dp.toPx(),
                        center = center
                    )
                    drawCircle(
                        color = selectedChannel.accentColor,
                        radius = 6.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.90f),
                        radius = 2.dp.toPx(),
                        center = center
                    )
                }
            }

            // Subtle Lightroom tonal axis labels inside bottom edge of the 4x4 grid
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("tone_curve_grid_labels"),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val labels = listOf("Blacks", "Shadows", "Midtones", "Highlights", "Whites")
                labels.forEach { zone ->
                    Text(
                        text = zone,
                        color = Color.White.copy(alpha = 0.62f),
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Curated Photographic Filters panel spanning 15 categories with real photo thumbnail previews
 * and continuous preset intensity blending (0%..100%).
 */
@Composable
fun FiltersEditorPanel(
    selectedFilter: PhotoFilterType,
    filterIntensity: Float,
    filterThumbnails: Map<PhotoFilterType, Bitmap>,
    onSelectFilter: (PhotoFilterType) -> Unit,
    onIntensityChanged: (Float) -> Unit,
    onIntensityCommitted: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf(FilterCategory.ALL) }

    val displayedPresets = remember(selectedCategory) {
        if (selectedCategory == FilterCategory.ALL) {
            PhotoFilterType.entries
        } else {
            listOf(PhotoFilterType.ORIGINAL) + PhotoFilterType.entries.filter { it.category == selectedCategory }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. 15-Category Chip Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterCategory.entries.forEach { cat ->
                val isActive = cat == selectedCategory
                Row(
                    modifier = Modifier
                        .height(30.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = isActive,
                            accentColor = StuDOFocusYellow
                        )
                        .clickable { selectedCategory = cat }
                        .padding(horizontal = 10.dp)
                        .testTag("filter_category_${cat.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = cat.title,
                        color = if (isActive) StuDOFocusYellow else StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 11.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // 2. Intensity Slider when a color grading preset is active
        AnimatedVisibility(visible = selectedFilter != PhotoFilterType.ORIGINAL) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassRecessedTrack(shape = RoundedCornerShape(14.dp), cornerRadius = 14.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.width(82.dp)) {
                    Text(
                        text = selectedFilter.displayName,
                        color = StuDOWhite,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Intensity ${(filterIntensity * 100f).roundToInt()}%",
                        color = StuDOFocusYellow,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }

                Slider(
                    value = filterIntensity,
                    onValueChange = onIntensityChanged,
                    onValueChangeFinished = onIntensityCommitted,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = StuDOFocusYellow,
                        activeTrackColor = StuDOFocusYellow,
                        inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .testTag("filter_intensity_slider")
                )
            }
        }

        // 3. Real Filtered Photo Thumbnail Strip
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(displayedPresets, key = { it.name }) { preset ->
                val isSelected = preset == selectedFilter
                val thumb = filterThumbnails[preset]

                Column(
                    modifier = Modifier
                        .width(78.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) StuDOFocusYellow.copy(alpha = 0.16f)
                            else Color.White.copy(alpha = 0.04f)
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 0.8.dp,
                            color = if (isSelected) StuDOFocusYellow else Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectFilter(preset) }
                        .padding(5.dp)
                        .testTag("filter_preset_${preset.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(preset.accentColor.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumb != null && !thumb.isRecycled) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = preset.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(preset.accentColor)
                            )
                        }
                    }

                    Text(
                        text = preset.displayName,
                        color = if (isSelected) StuDOFocusYellow else StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (selectedFilter != PhotoFilterType.ORIGINAL) {
            Text(
                text = "${selectedFilter.category.title} · ${selectedFilter.subtitle}",
                color = StuDOSilverMuted,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}
