package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CameraLensOption
import com.example.model.HardwareLensType
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOWhite
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal val MAJOR_DETENT_FOCAL_STOPS = listOf(0.5f, 1.0f, 2.0f, 5.0f)
private const val DIAL_DEGREES_PER_OCTAVE = 24f
private const val DETENT_SNAP_RADIUS_OCTAVES = 0.028f
private const val DETENT_PULL_RADIUS_OCTAVES = 0.048f
private const val ARC_AUTO_COLLAPSE_AFTER_RELEASE_MS = 1800L

/**
 * Computes dynamic lens preset ratios strictly from the active camera's genuine [minZoomRatio]..[maxZoomRatio].
 * Never fabricates zoom values or labels digital zoom as optical zoom.
 */
internal fun computeDynamicZoomPresets(minZoomRatio: Float, maxZoomRatio: Float): List<Float> {
    val safeMin = minZoomRatio.coerceAtLeast(0.1f)
    val safeMax = maxZoomRatio.coerceAtLeast(safeMin)
    val presets = mutableListOf<Float>()

    if (safeMin <= 0.65f) {
        val roundedWide = (safeMin * 10f).roundToInt() / 10f
        presets.add(if (abs(roundedWide - 0.5f) <= 0.1f) 0.5f else roundedWide)
    } else if (safeMin < 0.95f) {
        presets.add((safeMin * 10f).roundToInt() / 10f)
    }

    if (1.0f in safeMin..safeMax) {
        presets.add(1.0f)
    } else if (presets.isEmpty()) {
        presets.add(safeMin)
    }

    if (safeMax >= 2.0f) presets.add(2.0f)
    if (safeMax >= 5.0f) presets.add(5.0f)
    else if (safeMax >= 3.0f && safeMax < 5.0f) presets.add(3.0f)

    return presets.distinct()
}

internal data class ZoomDetentResult(
    val zoom: Float,
    val snappedStop: Float?
)

internal fun resolveMajorDetentStops(minZ: Float, maxZ: Float): List<Float> {
    val safeMin = minZ.coerceAtLeast(0.1f)
    val safeMax = maxZ.coerceAtLeast(safeMin)
    val stops = MAJOR_DETENT_FOCAL_STOPS.filter { it in (safeMin - 0.02f)..(safeMax + 0.02f) }
        .map { it.coerceIn(safeMin, safeMax) }
        .toMutableList()
    if (safeMin < 0.95f && stops.none { abs(it - safeMin) < 0.08f }) {
        stops.add(0, safeMin)
    }
    return stops.distinct()
}

/**
 * Applies a subtle magnetic detent around major focal stops (0.5x, 1.0x, 2.0x, 5.0x) in log-space
 * so the ring snaps cleanly without trapping continuous drags.
 */
internal fun applyMagneticZoomDetent(
    rawZoom: Float,
    minZ: Float,
    maxZ: Float,
    detentStops: List<Float> = resolveMajorDetentStops(minZ, maxZ)
): ZoomDetentResult {
    val clamped = rawZoom.coerceIn(minZ, maxZ)
    if (detentStops.isEmpty()) return ZoomDetentResult(clamped, null)

    val rawLog2 = log2(clamped.coerceAtLeast(0.05f))
    var closestStop = detentStops.first()
    var minDist = Float.MAX_VALUE
    for (stop in detentStops) {
        val dist = abs(rawLog2 - log2(stop.coerceAtLeast(0.05f)))
        if (dist < minDist) {
            minDist = dist
            closestStop = stop
        }
    }

    return when {
        minDist <= DETENT_SNAP_RADIUS_OCTAVES -> {
            ZoomDetentResult(closestStop.coerceIn(minZ, maxZ), closestStop)
        }
        minDist < DETENT_PULL_RADIUS_OCTAVES -> {
            val t = (minDist - DETENT_SNAP_RADIUS_OCTAVES) /
                (DETENT_PULL_RADIUS_OCTAVES - DETENT_SNAP_RADIUS_OCTAVES)
            val eased = t * t * (3f - 2f * t)
            val stopLog2 = log2(closestStop.coerceAtLeast(0.05f))
            val interpLog2 = stopLog2 + (rawLog2 - stopLog2) * eased
            ZoomDetentResult(2f.pow(interpLog2).coerceIn(minZ, maxZ), null)
        }
        else -> ZoomDetentResult(clamped, null)
    }
}

internal fun computeLogZoomAfterHorizontalDrag(
    startRawZoom: Float,
    dxPx: Float,
    dragPxPerOctave: Float,
    minZoomRatio: Float,
    maxZoomRatio: Float
): Float {
    val safeMin = minZoomRatio.coerceAtLeast(0.1f)
    val safeMax = maxZoomRatio.coerceAtLeast(safeMin)
    if (safeMax <= safeMin + 0.01f) return safeMin
    val minLog2 = log2(safeMin)
    val maxLog2 = log2(safeMax)
    val currentLog2 = log2(startRawZoom.coerceIn(safeMin, safeMax))
    // Dragging left (dxPx < 0) rotates higher numbers toward the center needle (zoom in).
    // Dragging right (dxPx > 0) rotates lower numbers toward the center needle (zoom out).
    val nextLog2 = (currentLog2 - (dxPx / dragPxPerOctave.coerceAtLeast(80f))).coerceIn(minLog2, maxLog2)
    return 2f.pow(nextLog2).coerceIn(safeMin, safeMax)
}

internal fun formatScaleFocalLabel(zoom: Float): String {
    return when {
        zoom < 1.0f -> String.format(Locale.US, "%.1f", zoom)
        abs(zoom - zoom.roundToInt()) < 0.05f -> "${zoom.roundToInt()}x"
        else -> "${String.format(Locale.US, "%.1f", zoom)}x"
    }
}

private fun buildScaleMajorLandmarks(
    minZoomRatio: Float,
    maxZoomRatio: Float,
    lensLandmarkZooms: List<Float>
): List<Float> {
    val safeMin = minZoomRatio.coerceAtLeast(0.1f)
    val safeMax = maxZoomRatio.coerceAtLeast(safeMin)
    val baseStops = listOf(0.5f, 1.0f, 2.0f, 3.0f, 5.0f, 10.0f, 15.0f, 20.0f, 30.0f)
    val merged = (baseStops + lensLandmarkZooms).filter {
        it in (safeMin - 0.02f)..(safeMax + 0.02f)
    }.map { it.coerceIn(safeMin, safeMax) }.toMutableList()

    if (merged.none { abs(it - safeMin) < 0.08f }) {
        merged.add(safeMin)
    }
    if (safeMax >= 3.0f && merged.none { abs(it - safeMax) < 0.4f }) {
        merged.add(safeMax)
    }
    return merged.sorted().distinctBy { (it * 10f).roundToInt() }
}

private fun buildScaleMinorTicks(
    minZoomRatio: Float,
    maxZoomRatio: Float,
    majorLandmarks: List<Float>
): List<Float> {
    val safeMin = minZoomRatio.coerceAtLeast(0.1f)
    val safeMax = maxZoomRatio.coerceAtLeast(safeMin)
    val ticks = mutableListOf<Float>()

    // 0.1x minor ticks up to 5.0x
    val fineCap = minOf(safeMax, 5.0f)
    if (fineCap >= safeMin) {
        val startTenth = ceil(safeMin * 10f - 0.001f).toInt()
        val endTenth = floor(fineCap * 10f + 0.001f).toInt()
        for (t in startTenth..endTenth) {
            val z = t / 10f
            if (majorLandmarks.none { abs(it - z) < 0.03f }) {
                ticks.add(z)
            }
        }
    }

    // 0.5x minor ticks between 5.0x and 10.0x
    if (safeMax > 5.0f) {
        val midCap = minOf(safeMax, 10.0f)
        val startHalf = ceil(maxOf(safeMin, 5.0f) * 2f + 0.001f).toInt()
        val endHalf = floor(midCap * 2f + 0.001f).toInt()
        for (h in startHalf..endHalf) {
            val z = h / 2f
            if (majorLandmarks.none { abs(it - z) < 0.08f }) {
                ticks.add(z)
            }
        }
    }

    // 1.0x minor ticks above 10.0x
    if (safeMax > 10.0f) {
        val startInt = ceil(maxOf(safeMin, 10.0f) + 0.001f).toInt()
        val endInt = floor(safeMax + 0.001f).toInt()
        for (i in startInt..endInt) {
            val z = i.toFloat()
            if (majorLandmarks.none { abs(it - z) < 0.15f }) {
                ticks.add(z)
            }
        }
    }

    return ticks
}

@Composable
fun CurvedZoomControl(
    zoomRatio: Float,
    minZoomRatio: Float,
    maxZoomRatio: Float,
    hapticsEnabled: Boolean,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    forceCompactPill: Boolean = false,
    idleCollapseDelayMs: Long = 3500L,
    arcAutoCollapseDelayMs: Long = ARC_AUTO_COLLAPSE_AFTER_RELEASE_MS,
    modeKey: Any? = null,
    lenses: List<CameraLensOption> = emptyList(),
    activeLensId: String? = null,
    activeLensType: HardwareLensType = HardwareLensType.MAIN,
    onLensSelected: ((CameraLensOption) -> Unit)? = null
) {
    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val canZoom = maxZoomRatio > minZoomRatio + 0.05f

    var isGestureArcActive by remember { mutableStateOf(false) }
    var isPinnedArcActive by remember { mutableStateOf(false) }
    var isPostDragArcHoldActive by remember { mutableStateOf(false) }
    var isTouchingOpenedArc by remember { mutableStateOf(false) }
    var collapsedByDroplet by remember { mutableStateOf(false) }
    var isIdleCollapsed by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var arcReleaseTick by remember { mutableIntStateOf(0) }

    val isCompactPill = forceCompactPill || isIdleCollapsed
    val isArcVisible = canZoom && (isGestureArcActive || isPinnedArcActive || isPostDragArcHoldActive || isTouchingOpenedArc)

    // Reset transient zoom state cleanly when switching camera modes or dense panels
    LaunchedEffect(forceCompactPill, modeKey) {
        isPinnedArcActive = false
        isGestureArcActive = false
        isPostDragArcHoldActive = false
        isTouchingOpenedArc = false
        collapsedByDroplet = false
        isIdleCollapsed = false
        interactionTick++
    }

    // Auto-collapse curved dial back into the compact zoom pill 1.8s after touch release
    LaunchedEffect(
        isPostDragArcHoldActive,
        isGestureArcActive,
        isTouchingOpenedArc,
        arcReleaseTick,
        arcAutoCollapseDelayMs
    ) {
        if (isPostDragArcHoldActive && !isGestureArcActive && !isTouchingOpenedArc) {
            delay(arcAutoCollapseDelayMs)
            isPostDragArcHoldActive = false
            isPinnedArcActive = false
            if (!forceCompactPill) {
                isIdleCollapsed = true
            }
            interactionTick++
        }
    }

    // In Photo/Video mode (not forceCompactPill), auto-collapse preset strip into small pill after inactivity
    LaunchedEffect(
        forceCompactPill,
        isIdleCollapsed,
        isGestureArcActive,
        isPinnedArcActive,
        isPostDragArcHoldActive,
        interactionTick,
        idleCollapseDelayMs
    ) {
        if (!forceCompactPill &&
            !isIdleCollapsed &&
            !isGestureArcActive &&
            !isPinnedArcActive &&
            !isPostDragArcHoldActive &&
            idleCollapseDelayMs > 0L
        ) {
            delay(idleCollapseDelayMs)
            isIdleCollapsed = true
        }
    }

    val latestZoom by rememberUpdatedState(zoomRatio)
    val latestMinZoom by rememberUpdatedState(minZoomRatio)
    val latestMaxZoom by rememberUpdatedState(maxZoomRatio)
    val latestOnZoomChange by rememberUpdatedState(onZoomChange)

    val arcProgress by animateFloatAsState(
        targetValue = if (isArcVisible) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "curved_zoom_arc_progress"
    )

    val pillAlpha = (1f - arcProgress * 1.4f).coerceIn(0f, 1f)
    var lastMinorTenthStep by remember { mutableIntStateOf((zoomRatio * 10f).roundToInt()) }
    var lastMajorDetentStop by remember { mutableStateOf<Float?>(null) }

    fun handleZoomStepAndHaptics(
        prevRawZoom: Float,
        nextRawZoom: Float,
        minZ: Float,
        maxZ: Float
    ): Float {
        val stops = resolveMajorDetentStops(minZ, maxZ)
        val detentResult = applyMagneticZoomDetent(nextRawZoom, minZ, maxZ, stops)
        val emittedZoom = detentResult.zoom

        // Check if drag crossed any major focal stop (0.5x, 1.0x, 2.0x, 5.0x)
        val crossedStop = stops.firstOrNull { stop ->
            (prevRawZoom < stop && nextRawZoom >= stop) ||
                (prevRawZoom > stop && nextRawZoom <= stop)
        }
        val activeStop = detentResult.snappedStop ?: crossedStop

        if (activeStop != null && lastMajorDetentStop != activeStop) {
            lastMajorDetentStop = activeStop
            lastMinorTenthStep = (emittedZoom * 10f).roundToInt()
            haptic.contextClick()
        } else {
            if (detentResult.snappedStop == null &&
                lastMajorDetentStop != null &&
                abs(log2(emittedZoom.coerceAtLeast(0.05f)) - log2(lastMajorDetentStop!!.coerceAtLeast(0.05f))) > DETENT_PULL_RADIUS_OCTAVES
            ) {
                lastMajorDetentStop = null
            }
            val minorStep = (emittedZoom * 10f).roundToInt()
            if (minorStep != lastMinorTenthStep) {
                lastMinorTenthStep = minorStep
                haptic.tick()
            }
        }
        return emittedZoom
    }

    val containerHeight by animateDpAsState(
        targetValue = if (isArcVisible) 148.dp else 38.dp,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "curved_zoom_container_height"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(containerHeight)
            .pointerInput(canZoom) {
                if (!canZoom) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var enteredArc = false
                    var rawDragZoom = latestZoom.coerceIn(latestMinZoom, latestMaxZoom)
                    var totalDx = 0f
                    val downTime = System.currentTimeMillis()
                    lastMinorTenthStep = (rawDragZoom * 10f).roundToInt()
                    lastMajorDetentStop = applyMagneticZoomDetent(
                        rawDragZoom,
                        latestMinZoom,
                        latestMaxZoom
                    ).snappedStop

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break

                        if (!change.pressed) {
                            break
                        }

                        val dx = change.positionChange().x
                        totalDx += dx

                        if (!enteredArc) {
                            val heldMs = System.currentTimeMillis() - downTime
                            if (abs(totalDx) > touchSlop || heldMs >= 180L) {
                                enteredArc = true
                                isGestureArcActive = true
                                isPinnedArcActive = false
                                isPostDragArcHoldActive = false
                                haptic.tick()
                            }
                        }

                        if (enteredArc) {
                            change.consume()
                            if (abs(dx) > 0.2f) {
                                val dragPxPerOctave = 124.dp.toPx().coerceAtLeast(160f)
                                val prevRaw = rawDragZoom
                                rawDragZoom = computeLogZoomAfterHorizontalDrag(
                                    startRawZoom = rawDragZoom,
                                    dxPx = dx,
                                    dragPxPerOctave = dragPxPerOctave,
                                    minZoomRatio = latestMinZoom,
                                    maxZoomRatio = latestMaxZoom
                                )
                                val snapped = handleZoomStepAndHaptics(
                                    prevRawZoom = prevRaw,
                                    nextRawZoom = rawDragZoom,
                                    minZ = latestMinZoom,
                                    maxZ = latestMaxZoom
                                )
                                latestOnZoomChange(snapped)
                            }
                        }
                    }

                    if (enteredArc) {
                        isGestureArcActive = false
                        isPostDragArcHoldActive = true
                        arcReleaseTick++
                        interactionTick++
                    }
                }
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        // 1. Dynamic Liquid Glass Zoom Pill (full preset strip or single compact zoom pill)
        if (pillAlpha > 0.02f) {
            val resolvedPresets = remember(lenses, minZoomRatio, maxZoomRatio) {
                if (lenses.isNotEmpty()) {
                    lenses
                } else {
                    computeDynamicZoomPresets(minZoomRatio, maxZoomRatio).map { ratio ->
                        val lbl = when {
                            ratio < 1.0f -> String.format(Locale.US, "%.1f", ratio)
                            abs(ratio - ratio.roundToInt()) < 0.05f -> "${ratio.roundToInt()}"
                            else -> String.format(Locale.US, "%.1f", ratio)
                        }
                        CameraLensOption(
                            id = "preset_$lbl",
                            label = lbl,
                            lensType = when {
                                ratio < 0.95f -> HardwareLensType.ULTRA_WIDE
                                ratio >= 1.5f -> HardwareLensType.TELEPHOTO
                                else -> HardwareLensType.MAIN
                            },
                            cameraId = "0",
                            displayMagnification = ratio
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .alpha(pillAlpha)
                    .scale(0.92f + 0.08f * pillAlpha)
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = 0.80f,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                    .liquidGlassRecessedTrack(
                        shape = RoundedCornerShape(24.dp),
                        cornerRadius = 24.dp,
                        coolHighlightAlpha = 0.28f,
                        warmHighlightAlpha = 0.05f
                    )
                    .padding(
                        horizontal = if (isCompactPill) 4.dp else 5.dp,
                        vertical = 4.dp
                    )
                    .testTag("zoom_chips_strip")
            ) {
                AnimatedVisibility(
                    visible = !isCompactPill,
                    enter = fadeIn(tween(180)) + expandHorizontally(
                        animationSpec = spring(
                            dampingRatio = 0.82f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        expandFrom = Alignment.Start
                    ),
                    exit = fadeOut(tween(140)) + shrinkHorizontally(
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        shrinkTowards = Alignment.End
                    )
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("zoom_presets_row")
                    ) {
                        resolvedPresets.forEach { lens ->
                            val isSelected = if (activeLensId != null && lenses.isNotEmpty()) {
                                lens.id == activeLensId
                            } else {
                                lens.lensType != HardwareLensType.MACRO &&
                                    abs(zoomRatio - lens.displayMagnification) < 0.15f
                            }
                            val beadScale by animateFloatAsState(
                                targetValue = if (isSelected) 1f else 0.94f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                                label = "zoom_chip_scale"
                            )
                            val chipModifier = if (isSelected) {
                                Modifier
                                    .scale(beadScale)
                                    .liquidGlassChipSurface(
                                        shape = CircleShape,
                                        cornerRadius = 14.dp,
                                        isActive = true,
                                        accentColor = ChampagneGold,
                                        activeFillAlpha = 0.20f
                                    )
                            } else {
                                Modifier.clip(CircleShape)
                            }

                            Box(
                                modifier = chipModifier
                                    .liquidTactileClickable(enabled = !isGestureArcActive && !isCompactPill) {
                                        isPinnedArcActive = false
                                        isPostDragArcHoldActive = false
                                        interactionTick++
                                        if (lenses.isNotEmpty() && onLensSelected != null) {
                                            onLensSelected(lens)
                                        } else {
                                            onZoomChange(lens.displayMagnification)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("zoom_preset_${lens.label}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = lens.label,
                                    color = if (isSelected) ChampagneGold else StuDOSilver.copy(alpha = 0.78f),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // Live magnification readout pill
                val readoutLabel = formatActiveZoomReadout(zoomRatio, activeLensType)
                val readoutModifier = if (isCompactPill) {
                    Modifier
                        .defaultMinSize(minWidth = 48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isPinnedArcActive) ChampagneGold.copy(alpha = 0.20f) else Color.Transparent
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                } else {
                    Modifier
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 14.dp,
                            isActive = isPinnedArcActive,
                            accentColor = ChampagneGold,
                            inactiveTopAlpha = 0.06f,
                            inactiveBottomAlpha = 0.16f,
                            activeFillAlpha = 0.20f
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                }

                Box(
                    modifier = Modifier
                        .semantics { contentDescription = "Zoom $readoutLabel" }
                        .liquidTactileClickable(enabled = !isGestureArcActive && (canZoom || (!forceCompactPill && isIdleCollapsed))) {
                            interactionTick++
                            isPostDragArcHoldActive = false
                            if (forceCompactPill) {
                                if (canZoom) {
                                    isPinnedArcActive = !isPinnedArcActive
                                }
                            } else if (isIdleCollapsed) {
                                isIdleCollapsed = false
                            } else {
                                if (canZoom) {
                                    isPinnedArcActive = !isPinnedArcActive
                                }
                            }
                        }
                        .then(readoutModifier)
                        .testTag("zoom_live_readout"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = readoutLabel,
                        color = when {
                            isPinnedArcActive -> ChampagneGold
                            isCompactPill -> ChampagneGold
                            else -> StuDOWhite.copy(alpha = 0.88f)
                        },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = if (isCompactPill) 12.sp else 11.sp,
                        fontWeight = if (isCompactPill) FontWeight.Bold else FontWeight.SemiBold
                    )
                }
            }
        }

        // 2. Expanded Curved Liquid Glass Crescent Zoom Dial (readable in FULL mode over bright backgrounds)
        if (arcProgress > 0.01f) {
            Box(
                modifier = Modifier
                    .width(328.dp)
                    .height(148.dp)
                    .alpha(arcProgress)
                    .scale(0.86f + 0.14f * arcProgress)
                    .pointerInput(isArcVisible, canZoom) {
                        if (!isArcVisible || !canZoom) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            collapsedByDroplet = false
                            val wasHoldActiveAtDown = isPostDragArcHoldActive
                            isTouchingOpenedArc = true
                            isPostDragArcHoldActive = false
                            var rawDragZoom = latestZoom.coerceIn(latestMinZoom, latestMaxZoom)
                            lastMinorTenthStep = (rawDragZoom * 10f).roundToInt()
                            lastMajorDetentStop = applyMagneticZoomDetent(
                                rawDragZoom,
                                latestMinZoom,
                                latestMaxZoom
                            ).snappedStop
                            var hasDragged = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val dx = change.positionChange().x
                                if (abs(dx) > 0.2f) {
                                    hasDragged = true
                                    change.consume()
                                    val dragPxPerOctave = 124.dp.toPx().coerceAtLeast(160f)
                                    val prevRaw = rawDragZoom
                                    rawDragZoom = computeLogZoomAfterHorizontalDrag(
                                        startRawZoom = rawDragZoom,
                                        dxPx = dx,
                                        dragPxPerOctave = dragPxPerOctave,
                                        minZoomRatio = latestMinZoom,
                                        maxZoomRatio = latestMaxZoom
                                    )
                                    val snapped = handleZoomStepAndHaptics(
                                        prevRawZoom = prevRaw,
                                        nextRawZoom = rawDragZoom,
                                        minZ = latestMinZoom,
                                        maxZ = latestMaxZoom
                                    )
                                    latestOnZoomChange(snapped)
                                }
                            }
                            isTouchingOpenedArc = false
                            if (!collapsedByDroplet && (hasDragged || wasHoldActiveAtDown)) {
                                isPinnedArcActive = false
                                isPostDragArcHoldActive = true
                                arcReleaseTick++
                            }
                            interactionTick++
                        }
                    }
                    .testTag("curved_zoom_arc"),
                contentAlignment = Alignment.TopCenter
            ) {
                val lensLandmarkZooms = remember(lenses) {
                    lenses.filter { it.lensType != HardwareLensType.MACRO }.map { it.displayMagnification }
                }
                CurvedZoomArcCanvas(
                    zoomRatio = zoomRatio,
                    minZoomRatio = minZoomRatio,
                    maxZoomRatio = maxZoomRatio,
                    arcProgress = arcProgress,
                    activeLensType = activeLensType,
                    lensLandmarkZooms = lensLandmarkZooms,
                    onCollapse = {
                        collapsedByDroplet = true
                        isPinnedArcActive = false
                        isPostDragArcHoldActive = false
                        isGestureArcActive = false
                        isTouchingOpenedArc = false
                        interactionTick++
                    }
                )
            }
        }
    }
}

private fun formatActiveZoomReadout(zoomRatio: Float, activeLensType: HardwareLensType): String {
    return if (activeLensType == HardwareLensType.MACRO) {
        if (zoomRatio < 1.08f) "Macro" else "Macro ${String.format(Locale.US, "%.1f", zoomRatio)}x"
    } else {
        "${String.format(Locale.US, "%.1f", zoomRatio)}x"
    }
}

@Composable
private fun CurvedZoomArcCanvas(
    zoomRatio: Float,
    minZoomRatio: Float,
    maxZoomRatio: Float,
    arcProgress: Float,
    activeLensType: HardwareLensType = HardwareLensType.MAIN,
    lensLandmarkZooms: List<Float> = emptyList(),
    onCollapse: () -> Unit
) {
    val backdropHolder = LocalLiveGlassBackdrop.current
    var offsetInRoot by remember { mutableStateOf(Offset.Zero) }
    val textMeasurer = rememberTextMeasurer()

    val safeMin = minZoomRatio.coerceAtLeast(0.1f)
    val safeMax = maxZoomRatio.coerceAtLeast(safeMin)
    val clampedZoom = zoomRatio.coerceIn(safeMin, safeMax)
    val activeLog2 = log2(clampedZoom)

    val majorLandmarks = remember(safeMin, safeMax, lensLandmarkZooms) {
        buildScaleMajorLandmarks(safeMin, safeMax, lensLandmarkZooms)
    }
    val minorTicks = remember(safeMin, safeMax, majorLandmarks) {
        buildScaleMinorTicks(safeMin, safeMax, majorLandmarks)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (backdropHolder != null) {
                    val pos = coords.positionInRoot()
                    if (pos != offsetInRoot) {
                        offsetInRoot = pos
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val centerX = w / 2f

            // Crescent geometry: rounded frosted Liquid Glass arc below the readout pill
            val arcRadius = w * 0.90f
            val topY = 38.dp.toPx()
            val arcCenterY = topY + arcRadius
            val bandThickness = 56.dp.toPx()
            val innerR = arcRadius - bandThickness
            val midR = (arcRadius + innerR) * 0.5f
            val capR = bandThickness * 0.5f
            val halfSpanDeg = 30f
            val startAngle = -90f - halfSpanDeg
            val endAngle = -90f + halfSpanDeg
            val sweepAngle = halfSpanDeg * 2f

            val topArcCenter = Offset(centerX, arcCenterY)
            val rectOuter = Rect(
                left = centerX - arcRadius,
                top = arcCenterY - arcRadius,
                right = centerX + arcRadius,
                bottom = arcCenterY + arcRadius
            )
            val rectInner = Rect(
                left = centerX - innerR,
                top = arcCenterY - innerR,
                right = centerX + innerR,
                bottom = arcCenterY + innerR
            )

            // Build tangent-continuous rounded crescent pill Path
            val startRad = startAngle * (PI / 180.0)
            val endRad = endAngle * (PI / 180.0)
            val rightCapCenter = Offset(
                centerX + midR * cos(endRad).toFloat(),
                arcCenterY + midR * sin(endRad).toFloat()
            )
            val leftCapCenter = Offset(
                centerX + midR * cos(startRad).toFloat(),
                arcCenterY + midR * sin(startRad).toFloat()
            )
            val rightCapRect = Rect(
                left = rightCapCenter.x - capR,
                top = rightCapCenter.y - capR,
                right = rightCapCenter.x + capR,
                bottom = rightCapCenter.y + capR
            )
            val leftCapRect = Rect(
                left = leftCapCenter.x - capR,
                top = leftCapCenter.y - capR,
                right = leftCapCenter.x + capR,
                bottom = leftCapCenter.y + capR
            )

            val crescentPath = Path().apply {
                arcTo(rectOuter, startAngle, sweepAngle, forceMoveTo = true)
                arcTo(rightCapRect, endAngle, 180f, forceMoveTo = false)
                arcTo(rectInner, endAngle, -sweepAngle, forceMoveTo = false)
                arcTo(leftCapRect, startAngle + 180f, 180f, forceMoveTo = false)
                close()
            }

            // 1. Frosted Liquid Glass Crescent Backdrop (rgba(18, 18, 22, 0.62) + real-time blurred backdrop)
            clipPath(crescentPath) {
                drawLiveGlassBackdrop(backdropHolder, offsetInRoot)

                drawPath(
                    path = crescentPath,
                    color = Color(0xFF121216).copy(alpha = 0.62f * arcProgress)
                )

                // Subtle top specular sheen & lower depth inside the crescent glass pill
                drawPath(
                    path = crescentPath,
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = 0.08f * arcProgress),
                            0.42f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.22f * arcProgress)
                        ),
                        startY = topY,
                        endY = topY + bandThickness + 36.dp.toPx()
                    )
                )

                // Smooth horizontal edge-fade helper (fades ticks and labels cleanly at crescent ends)
                val fadeStartDeg = halfSpanDeg * 0.54f
                val fadeEndDeg = halfSpanDeg - 2.0f
                fun edgeFadeAlpha(relDeg: Float): Float {
                    val absDeg = abs(relDeg)
                    if (absDeg >= fadeEndDeg) return 0f
                    if (absDeg <= fadeStartDeg) return 1f
                    val t = ((absDeg - fadeStartDeg) / (fadeEndDeg - fadeStartDeg)).coerceIn(0f, 1f)
                    return 1f - t * t * (3f - 2f * t)
                }

                // 2. Minor 0.1x logarithmic ticks
                val rOuterMinor = arcRadius - 8.dp.toPx()
                val rInnerMinor = rOuterMinor - 7.5.dp.toPx()
                for (tickZoom in minorTicks) {
                    val relDeg = (log2(tickZoom.coerceAtLeast(0.05f)) - activeLog2) * DIAL_DEGREES_PER_OCTAVE
                    val fade = edgeFadeAlpha(relDeg)
                    if (fade > 0.02f) {
                        val rad = (relDeg - 90f) * (PI / 180.0)
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        drawLine(
                            color = Color.White.copy(alpha = 0.44f * fade * arcProgress),
                            start = Offset(topArcCenter.x + rInnerMinor * cosA, topArcCenter.y + rInnerMinor * sinA),
                            end = Offset(topArcCenter.x + rOuterMinor * cosA, topArcCenter.y + rOuterMinor * sinA),
                            strokeWidth = 0.95.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // 3. Major focal ticks and tiny monospaced labels (0.5, 1x, 2x, 3x, 5x)
                val rOuterMajor = arcRadius - 6.dp.toPx()
                val rInnerMajor = rOuterMajor - 13.5.dp.toPx()
                val rLabel = arcRadius - 35.dp.toPx()
                for (lm in majorLandmarks) {
                    val relDeg = (log2(lm.coerceAtLeast(0.05f)) - activeLog2) * DIAL_DEGREES_PER_OCTAVE
                    val fade = edgeFadeAlpha(relDeg)
                    if (fade > 0.02f) {
                        val rad = (relDeg - 90f) * (PI / 180.0)
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        val isActiveLandmark = abs(relDeg) < 2.2f
                        val tickColor = if (isActiveLandmark) {
                            ChampagneGold
                        } else {
                            Color.White.copy(alpha = 0.90f)
                        }

                        drawLine(
                            color = tickColor.copy(alpha = tickColor.alpha * fade * arcProgress),
                            start = Offset(topArcCenter.x + rInnerMajor * cosA, topArcCenter.y + rInnerMajor * sinA),
                            end = Offset(topArcCenter.x + rOuterMajor * cosA, topArcCenter.y + rOuterMajor * sinA),
                            strokeWidth = if (isActiveLandmark) 2.0.dp.toPx() else 1.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        val labelText = formatScaleFocalLabel(lm)
                        val textColor = if (isActiveLandmark) {
                            ChampagneGold.copy(alpha = fade * arcProgress)
                        } else {
                            StuDOWhite.copy(alpha = 0.86f * fade * arcProgress)
                        }
                        val measured = textMeasurer.measure(
                            text = labelText,
                            style = TextStyle(
                                color = textColor,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = if (isActiveLandmark) FontWeight.Bold else FontWeight.SemiBold
                            )
                        )
                        val labelCenter = Offset(
                            topArcCenter.x + rLabel * cosA,
                            topArcCenter.y + rLabel * sinA
                        )
                        rotate(degrees = relDeg, pivot = labelCenter) {
                            drawText(
                                textLayoutResult = measured,
                                topLeft = Offset(
                                    labelCenter.x - measured.size.width * 0.5f,
                                    labelCenter.y - measured.size.height * 0.5f
                                )
                            )
                        }
                    }
                }

                // Subtle edge-fade gradient overlay inside both crescent ends for optical depth
                drawPath(
                    path = crescentPath,
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xFF0E0E12).copy(alpha = 0.58f * arcProgress),
                            0.14f to Color.Transparent,
                            0.86f to Color.Transparent,
                            1.0f to Color(0xFF0E0E12).copy(alpha = 0.58f * arcProgress)
                        )
                    )
                )
            }

            // 4. 1dp specular top-edge white gradient border around the Liquid Glass crescent pill
            drawPath(
                path = crescentPath,
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.36f * arcProgress),
                        0.38f to Color.White.copy(alpha = 0.16f * arcProgress),
                        1.0f to Color.White.copy(alpha = 0.06f * arcProgress)
                    ),
                    startY = topY,
                    endY = topY + bandThickness + 36.dp.toPx()
                ),
                style = Stroke(
                    width = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // 5. Stationary Champagne Gold (#E2B144) center indicator needle directly below the live zoom readout pill
            val needleTopY = topY - 4.5.dp.toPx()
            val needleBottomY = topY + 23.dp.toPx()
            drawLine(
                color = ChampagneGold.copy(alpha = 0.24f * arcProgress),
                start = Offset(centerX, needleTopY),
                end = Offset(centerX, needleBottomY),
                strokeWidth = 5.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = ChampagneGold.copy(alpha = 0.98f * arcProgress),
                start = Offset(centerX, needleTopY),
                end = Offset(centerX, needleBottomY),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Frosted Glass Magnification Droplet showing active magnification
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, 2.dp.roundToPx()) }
                .scale(1.04f)
                .liquidGlassSurface(
                    shape = RoundedCornerShape(18.dp),
                    cornerRadius = 18.dp,
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.32f,
                    warmHighlightAlpha = 0.05f,
                    specularSheenAlpha = 0.14f,
                    internalShadowAlpha = 0.12f,
                    activeGlowColor = ChampagneGold
                )
                .liquidTactileClickable { onCollapse() }
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .testTag("curved_zoom_droplet"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formatActiveZoomReadout(zoomRatio, activeLensType),
                color = StuDOWhite,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp
            )
        }
    }
}
