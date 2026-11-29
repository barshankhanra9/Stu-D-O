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
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CameraUiState
import com.example.model.FocusPeakingColor
import com.example.model.FocusPeakingSensitivity
import com.example.model.ProAssistPopover
import com.example.model.ProControlTab
import com.example.model.ProWhitebalanceMode
import com.example.model.ZebraThreshold
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

private const val MANUAL_FOCUS_DIAL_STEPS = 32

@Composable
fun ProControlsBar(
    uiState: CameraUiState,
    onTabSelected: (ProControlTab) -> Unit,
    onIsoChanged: (Int?) -> Unit,
    onShutterChanged: (Long?) -> Unit,
    onEvChanged: (Int) -> Unit,
    onFocusChanged: (Float?, Boolean) -> Unit,
    onWhiteBalanceChanged: (ProWhitebalanceMode) -> Unit,
    onResetAll: () -> Unit,
    onToggleFocusPeaking: () -> Unit = {},
    onToggleZebraStripes: () -> Unit = {},
    onSelectAssistPopover: (ProAssistPopover) -> Unit = {},
    onFocusPeakingColorChanged: (FocusPeakingColor) -> Unit = {},
    onFocusPeakingSensitivityChanged: (FocusPeakingSensitivity) -> Unit = {},
    onZebraThresholdChanged: (ZebraThreshold) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val proSettings = uiState.proSettings
    val proCaps = uiState.proCapabilities
    val haptic = rememberStuDOHaptic(uiState.isHapticFeedbackEnabled)
    val density = LocalDensity.current
    val onePxWidth = with(density) { 1f.toDp() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Compact Liquid Glass Customization Popover for Focus Peaking or Zebra Stripes
        AnimatedVisibility(
            visible = uiState.activeProAssistPopover != ProAssistPopover.NONE,
            enter = fadeIn(tween(160)) + expandVertically(),
            exit = fadeOut(tween(140)) + shrinkVertically()
        ) {
            ProAssistPopoverPanel(
                popover = uiState.activeProAssistPopover,
                peakingColor = uiState.focusPeakingColor,
                peakingSensitivity = uiState.focusPeakingSensitivity,
                zebraThreshold = uiState.zebraThreshold,
                onSelectPeakingColor = { color ->
                    haptic.tick()
                    onFocusPeakingColorChanged(color)
                },
                onSelectPeakingSensitivity = { sens ->
                    haptic.tick()
                    onFocusPeakingSensitivityChanged(sens)
                },
                onSelectZebraThreshold = { threshold ->
                    haptic.tick()
                    onZebraThresholdChanged(threshold)
                },
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        // Pro Mode Liquid Glass Visual Assist Toolbar docked cleanly on top: [ PEAK ▾ ] [ ZEBRA ▾ ] ([ RESET ])
        Row(
            modifier = Modifier
                .padding(bottom = 6.dp)
                .testTag("pro_assist_toolbar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProPeakingTogglePill(
                isEnabled = uiState.isFocusPeakingEnabled,
                color = uiState.focusPeakingColor,
                sensitivity = uiState.focusPeakingSensitivity,
                isPopoverOpen = uiState.activeProAssistPopover == ProAssistPopover.FOCUS_PEAKING,
                onToggle = {
                    haptic.tick()
                    onToggleFocusPeaking()
                },
                onOpenOptions = {
                    haptic.confirm()
                    onSelectAssistPopover(ProAssistPopover.FOCUS_PEAKING)
                }
            )

            ProZebraTogglePill(
                isEnabled = uiState.isZebraStripesEnabled,
                threshold = uiState.zebraThreshold,
                isPopoverOpen = uiState.activeProAssistPopover == ProAssistPopover.ZEBRA,
                onToggle = {
                    haptic.tick()
                    onToggleZebraStripes()
                },
                onOpenOptions = {
                    haptic.confirm()
                    onSelectAssistPopover(ProAssistPopover.ZEBRA)
                }
            )

            if (!proSettings.isAuto) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(16.dp),
                            cornerRadius = 16.dp,
                            isActive = true,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(role = Role.Button) {
                            haptic.confirm()
                            onResetAll()
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("pro_tab_reset"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "RESET",
                        color = ChampagneGold,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Smoothly expanding Precision Rotary Dial above the unified control bar
        AnimatedVisibility(
            visible = uiState.activeProTab != ProControlTab.NONE,
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
            ),
            exit = fadeOut(tween(140)) + shrinkVertically()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        cornerRadius = 20.dp,
                        topColor = LiquidGlassSurfaceFill,
                        bottomColor = GlassObsidianBottom.copy(alpha = 0.56f),
                        borderWidth = 1.dp,
                        coolHighlightAlpha = 0.28f,
                        warmHighlightAlpha = 0.05f,
                        specularSheenAlpha = 0.14f
                    )
                    .pointerInput(Unit) { detectTapGestures { /* absorb inside pro drawer taps */ } }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("pro_parameter_drawer")
            ) {
                when (uiState.activeProTab) {
                    ProControlTab.ISO -> {
                        val labels = remember(proCaps.supportedIsos) {
                            listOf("AUTO") + proCaps.supportedIsos.map { it.toString() }
                        }
                        val selectedIdx = remember(proSettings.iso, proCaps.supportedIsos) {
                            val iso = proSettings.iso
                            if (iso == null) 0
                            else (proCaps.supportedIsos.indexOf(iso).takeIf { it >= 0 } ?: 0) + 1
                        }
                        val readout = proSettings.iso?.let { "ISO $it" } ?: "AUTO"
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ProDialHeaderRow(
                                title = "ISO SENSITIVITY",
                                value = readout,
                                actionLabel = if (proSettings.iso != null) "AUTO" else null,
                                onActionClick = {
                                    haptic.tick()
                                    onIsoChanged(null)
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ProPrecisionRotaryDial(
                                labels = labels,
                                selectedIndex = selectedIdx,
                                hapticsEnabled = uiState.isHapticFeedbackEnabled,
                                onSelectIndex = { idx ->
                                    if (idx == 0) onIsoChanged(null)
                                    else proCaps.supportedIsos.getOrNull(idx - 1)?.let(onIsoChanged)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pro_rotary_dial_iso")
                            )
                        }
                    }

                    ProControlTab.SHUTTER -> {
                        val labels = remember(proCaps.supportedShutterSpeeds) {
                            listOf("AUTO") + proCaps.supportedShutterSpeeds.map(::formatShutterDialLabel)
                        }
                        val selectedIdx = remember(proSettings.shutterSpeedNanos, proCaps.supportedShutterSpeeds) {
                            val speed = proSettings.shutterSpeedNanos
                            if (speed == null) 0
                            else (proCaps.supportedShutterSpeeds.indexOf(speed).takeIf { it >= 0 } ?: 0) + 1
                        }
                        val readout = proSettings.formatShutter()
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ProDialHeaderRow(
                                title = "SHUTTER SPEED",
                                value = readout,
                                actionLabel = if (proSettings.shutterSpeedNanos != null) "AUTO" else null,
                                onActionClick = {
                                    haptic.tick()
                                    onShutterChanged(null)
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ProPrecisionRotaryDial(
                                labels = labels,
                                selectedIndex = selectedIdx,
                                hapticsEnabled = uiState.isHapticFeedbackEnabled,
                                onSelectIndex = { idx ->
                                    if (idx == 0) onShutterChanged(null)
                                    else proCaps.supportedShutterSpeeds.getOrNull(idx - 1)?.let(onShutterChanged)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pro_rotary_dial_shutter")
                            )
                        }
                    }

                    ProControlTab.EV -> {
                        val evSteps = remember(proCaps.minEv, proCaps.maxEv) {
                            (proCaps.minEv..proCaps.maxEv).toList()
                        }
                        val labels = remember(evSteps, proCaps.evStep) {
                            evSteps.map { step ->
                                if (step == 0) "0.0"
                                else String.format(Locale.US, "%+.1f", step * proCaps.evStep)
                            }
                        }
                        val selectedIdx = remember(proSettings.evCompensation, evSteps) {
                            evSteps.indexOf(proSettings.evCompensation).coerceAtLeast(0)
                        }
                        val evVal = proSettings.evCompensation * proCaps.evStep
                        val readout = String.format(Locale.US, "%+.1f EV", evVal)

                        Column(modifier = Modifier.fillMaxWidth()) {
                            ProDialHeaderRow(
                                title = "EXPOSURE COMPENSATION",
                                value = readout,
                                actionLabel = if (proSettings.evCompensation != 0) "0.0 EV" else null,
                                onActionClick = {
                                    haptic.tick()
                                    onEvChanged(0)
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ProPrecisionRotaryDial(
                                labels = labels,
                                selectedIndex = selectedIdx,
                                hapticsEnabled = uiState.isHapticFeedbackEnabled,
                                onSelectIndex = { idx ->
                                    evSteps.getOrNull(idx)?.let(onEvChanged)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pro_rotary_dial_ev")
                            )
                        }
                    }

                    ProControlTab.FOCUS -> {
                        val isManualFocusSupported = proCaps.isManualFocusSupported
                        val maxFocus = proCaps.maxFocusDistance.coerceAtLeast(0.01f)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ProValuePill(
                                        label = "AUTO (AF)",
                                        isSelected = !proSettings.isManualFocus || !isManualFocusSupported,
                                        onClick = {
                                            haptic.tick()
                                            onFocusChanged(null, false)
                                        },
                                        modifier = Modifier.testTag("pro_focus_af_pill")
                                    )
                                    ProValuePill(
                                        label = "MANUAL (MF)",
                                        isSelected = proSettings.isManualFocus && isManualFocusSupported,
                                        enabled = isManualFocusSupported,
                                        onClick = {
                                            haptic.tick()
                                            onFocusChanged(proSettings.focusDistance ?: 2.0f, true)
                                        },
                                        modifier = Modifier.testTag("pro_focus_mf_pill")
                                    )
                                }
                                if (!isManualFocusSupported) {
                                    Text(
                                        text = stringResource(R.string.pro_focus_fixed_lens),
                                        color = StuDOSilverMuted,
                                        fontFamily = PlusJakartaSansFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.testTag("pro_focus_fixed_hint")
                                    )
                                } else if (proSettings.isManualFocus) {
                                    val dist = proSettings.focusDistance ?: 0f
                                    val distText = if (dist <= 0.05f) "∞ Inf" else String.format(Locale.US, "%.2fm", 1.0f / dist)
                                    Text(
                                        text = distText,
                                        color = ChampagneGold,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (isManualFocusSupported && proSettings.isManualFocus) {
                                Spacer(modifier = Modifier.height(6.dp))
                                val labels = remember(maxFocus) {
                                    (0..MANUAL_FOCUS_DIAL_STEPS).map { step ->
                                        val diopters = (step.toFloat() / MANUAL_FOCUS_DIAL_STEPS.toFloat()) * maxFocus
                                        if (diopters <= 0.05f) "∞"
                                        else String.format(Locale.US, "%.1fm", 1.0f / diopters)
                                    }
                                }
                                val currentDist = (proSettings.focusDistance ?: 0f).coerceIn(0f, maxFocus)
                                val selectedIdx = ((currentDist / maxFocus) * MANUAL_FOCUS_DIAL_STEPS)
                                    .roundToInt()
                                    .coerceIn(0, MANUAL_FOCUS_DIAL_STEPS)
                                ProPrecisionRotaryDial(
                                    labels = labels,
                                    selectedIndex = selectedIdx,
                                    hapticsEnabled = uiState.isHapticFeedbackEnabled,
                                    onSelectIndex = { idx ->
                                        val diopters = (idx.toFloat() / MANUAL_FOCUS_DIAL_STEPS.toFloat()) * maxFocus
                                        onFocusChanged(diopters, true)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pro_rotary_dial_focus")
                                )
                            }
                        }
                    }

                    ProControlTab.WB -> {
                        val modes = proCaps.supportedAwbModes
                        val labels = remember(modes) {
                            modes.map { mode -> mode.kelvinText }
                        }
                        val selectedIdx = remember(proSettings.whiteBalance, modes) {
                            modes.indexOf(proSettings.whiteBalance).coerceAtLeast(0)
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ProDialHeaderRow(
                                title = "WHITE BALANCE",
                                value = "${proSettings.whiteBalance.displayName} ${proSettings.whiteBalance.kelvinText}",
                                actionLabel = if (proSettings.whiteBalance != ProWhitebalanceMode.AUTO) "AUTO" else null,
                                onActionClick = {
                                    haptic.tick()
                                    onWhiteBalanceChanged(ProWhitebalanceMode.AUTO)
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ProPrecisionRotaryDial(
                                labels = labels,
                                selectedIndex = selectedIdx,
                                hapticsEnabled = uiState.isHapticFeedbackEnabled,
                                onSelectIndex = { idx ->
                                    modes.getOrNull(idx)?.let(onWhiteBalanceChanged)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pro_rotary_dial_wb")
                            )
                        }
                    }

                    ProControlTab.NONE -> {}
                }
            }
        }

        // Unified Single Frosted Glass Control Bar: ISO | S | EV | FOCUS | WB with thin 1px vertical dividers
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    cornerRadius = 20.dp,
                    topColor = LiquidGlassSurfaceFill,
                    bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.28f,
                    warmHighlightAlpha = 0.05f,
                    specularSheenAlpha = 0.14f
                )
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag("pro_unified_control_bar")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // ISO Cell
                val isoText = proSettings.iso?.toString() ?: "AUTO"
                ProTabCell(
                    title = "ISO",
                    value = isoText,
                    isActive = uiState.activeProTab == ProControlTab.ISO,
                    isModified = proSettings.iso != null,
                    onClick = {
                        haptic.tick()
                        val next = if (uiState.activeProTab == ProControlTab.ISO) ProControlTab.NONE else ProControlTab.ISO
                        onTabSelected(next)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pro_tab_iso")
                )

                ProBarVerticalDivider(widthDp = onePxWidth)

                // Shutter Cell
                val shutterText = proSettings.formatShutter()
                ProTabCell(
                    title = "S",
                    value = shutterText,
                    isActive = uiState.activeProTab == ProControlTab.SHUTTER,
                    isModified = proSettings.shutterSpeedNanos != null,
                    onClick = {
                        haptic.tick()
                        val next = if (uiState.activeProTab == ProControlTab.SHUTTER) ProControlTab.NONE else ProControlTab.SHUTTER
                        onTabSelected(next)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pro_tab_shutter")
                )

                ProBarVerticalDivider(widthDp = onePxWidth)

                // EV Cell
                val evVal = proSettings.evCompensation * proCaps.evStep
                val evText = if (proSettings.evCompensation == 0) "0.0" else String.format(Locale.US, "%+.1f", evVal)
                ProTabCell(
                    title = "EV",
                    value = evText,
                    isActive = uiState.activeProTab == ProControlTab.EV,
                    isModified = proSettings.evCompensation != 0,
                    onClick = {
                        haptic.tick()
                        val next = if (uiState.activeProTab == ProControlTab.EV) ProControlTab.NONE else ProControlTab.EV
                        onTabSelected(next)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pro_tab_ev")
                )

                ProBarVerticalDivider(widthDp = onePxWidth)

                // Focus Cell
                val focusText = when {
                    !proCaps.isManualFocusSupported -> "FIXED"
                    proSettings.isManualFocus -> "MF"
                    else -> "AF"
                }
                ProTabCell(
                    title = "FOCUS",
                    value = focusText,
                    isActive = uiState.activeProTab == ProControlTab.FOCUS,
                    isModified = proSettings.isManualFocus && proCaps.isManualFocusSupported,
                    onClick = {
                        haptic.tick()
                        val next = if (uiState.activeProTab == ProControlTab.FOCUS) ProControlTab.NONE else ProControlTab.FOCUS
                        onTabSelected(next)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pro_tab_focus")
                )

                ProBarVerticalDivider(widthDp = onePxWidth)

                // WB Cell
                val wbText = proSettings.whiteBalance.kelvinText
                ProTabCell(
                    title = "WB",
                    value = wbText,
                    isActive = uiState.activeProTab == ProControlTab.WB,
                    isModified = proSettings.whiteBalance != ProWhitebalanceMode.AUTO,
                    onClick = {
                        haptic.tick()
                        val next = if (uiState.activeProTab == ProControlTab.WB) ProControlTab.NONE else ProControlTab.WB
                        onTabSelected(next)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pro_tab_wb")
                )
            }
        }
    }
}

@Composable
private fun ProBarVerticalDivider(widthDp: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .width(widthDp)
            .height(24.dp)
            .background(Color.White.copy(alpha = 0.16f))
    )
}

@Composable
private fun ProDialHeaderRow(
    title: String,
    value: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = StuDOSilverMuted,
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            maxLines = 1,
            softWrap = false
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (actionLabel != null && onActionClick != null) {
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(10.dp),
                            cornerRadius = 10.dp,
                            isActive = false,
                            accentColor = ChampagneGold
                        )
                        .liquidTactileClickable(role = Role.Button, onClick = onActionClick)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = actionLabel,
                        color = StuDOWhite.copy(alpha = 0.88f),
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                }
            }
            Text(
                text = value,
                color = ChampagneGold,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ProPrecisionRotaryDial(
    labels: List<String>,
    selectedIndex: Int,
    hapticsEnabled: Boolean,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (labels.isEmpty()) return

    val haptic = rememberStuDOHaptic(hapticsEnabled)
    val latestOnSelect by rememberUpdatedState(onSelectIndex)
    val clampedIdx = selectedIndex.coerceIn(0, labels.lastIndex)

    var isDragging by remember { mutableStateOf(false) }
    var dragIndexFloat by remember { mutableFloatStateOf(clampedIdx.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(clampedIdx) }

    val animatedIndex by animateFloatAsState(
        targetValue = if (isDragging) dragIndexFloat else clampedIdx.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "pro_rotary_dial_index"
    )
    val activeFloatIndex = if (isDragging) dragIndexFloat else animatedIndex

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val stepSpacingPx = with(density) { 46.dp.toPx() }
    val subTicksPerStep = 4

    val activeLabelStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
    val inactiveLabelStyle = remember {
        TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium
        )
    }

    Box(
        modifier = modifier
            .height(54.dp)
            .liquidGlassRecessedTrack(
                shape = RoundedCornerShape(14.dp),
                cornerRadius = 14.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f,
                enableLiveBackdropBlur = false
            )
            .pointerInput(labels.size, clampedIdx) {
                detectTapGestures { offset ->
                    val centerX = size.width / 2f
                    val targetIdx = (clampedIdx + ((offset.x - centerX) / stepSpacingPx).roundToInt())
                        .coerceIn(0, labels.lastIndex)
                    if (targetIdx != clampedIdx) {
                        haptic.tick()
                        lastHapticIndex = targetIdx
                        latestOnSelect(targetIdx)
                    }
                }
            }
            .pointerInput(labels.size, clampedIdx) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragIndexFloat = clampedIdx.toFloat()
                        lastHapticIndex = clampedIdx
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragIndexFloat = (dragIndexFloat - dragAmount / stepSpacingPx)
                            .coerceIn(0f, labels.lastIndex.toFloat())
                        val snapped = dragIndexFloat.roundToInt().coerceIn(0, labels.lastIndex)
                        if (snapped != lastHapticIndex) {
                            lastHapticIndex = snapped
                            haptic.tick()
                            latestOnSelect(snapped)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val snapped = dragIndexFloat.roundToInt().coerceIn(0, labels.lastIndex)
                        latestOnSelect(snapped)
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val baseArcY = size.height * 0.56f
            val arcLiftPx = 7.dp.toPx()

            // Soft Champagne Gold radial highlight behind center needle
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ChampagneGold.copy(alpha = 0.20f),
                        ChampagneGold.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(centerX, size.height * 0.50f),
                    radius = 34.dp.toPx()
                ),
                radius = 34.dp.toPx(),
                center = Offset(centerX, size.height * 0.50f)
            )

            // Draw tick marks and labels curving slightly upward at edges like a physical rotary ring
            val visibleRadiusSteps = (size.width / 2f / stepSpacingPx) + 1.2f
            val firstSubTick = ((activeFloatIndex - visibleRadiusSteps) * subTicksPerStep).toInt()
                .coerceAtLeast(0)
            val lastSubTick = ((activeFloatIndex + visibleRadiusSteps) * subTicksPerStep).toInt()
                .coerceAtMost(labels.lastIndex * subTicksPerStep)

            for (subIdx in firstSubTick..lastSubTick) {
                val indexPos = subIdx.toFloat() / subTicksPerStep.toFloat()
                val deltaSteps = indexPos - activeFloatIndex
                val x = centerX + deltaSteps * stepSpacingPx
                if (x < -16f || x > size.width + 16f) continue

                val edgeNorm = ((x - centerX) / (size.width / 2f)).coerceIn(-1f, 1f)
                val curveOffset = (1f - cos(edgeNorm * 1.15f)) * arcLiftPx
                val fade = (1f - abs(edgeNorm) * 0.72f).coerceIn(0.15f, 1f)

                val isMajor = subIdx % subTicksPerStep == 0
                val distPx = abs(x - centerX)
                val isSelectedStop = isMajor && distPx < stepSpacingPx * 0.35f

                val tickTop = baseArcY + curveOffset - (if (isMajor) 9.dp.toPx() else 4.5.dp.toPx())
                val tickBottom = baseArcY + curveOffset + (if (isMajor) 4.dp.toPx() else 2.5.dp.toPx())
                val tickColor = when {
                    isSelectedStop -> ChampagneGold
                    isMajor -> Color.White.copy(alpha = 0.68f * fade)
                    else -> Color.White.copy(alpha = 0.26f * fade)
                }

                drawLine(
                    color = tickColor,
                    start = Offset(x, tickTop),
                    end = Offset(x, tickBottom),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )

                if (isMajor) {
                    val stepIndex = subIdx / subTicksPerStep
                    val labelText = labels[stepIndex]
                    val measured = textMeasurer.measure(
                        text = labelText,
                        style = if (isSelectedStop) activeLabelStyle else inactiveLabelStyle
                    )
                    val labelX = (x - measured.size.width / 2f)
                    val labelY = (baseArcY + curveOffset - 23.dp.toPx()).coerceAtLeast(3.dp.toPx())
                    if (labelX + measured.size.width > 4f && labelX < size.width - 4f) {
                        drawText(
                            textLayoutResult = measured,
                            color = if (isSelectedStop) ChampagneGold else StuDOWhite.copy(alpha = 0.78f * fade),
                            topLeft = Offset(labelX, labelY)
                        )
                    }
                }
            }

            // Center precision needle + Champagne Gold top index triangle
            val needleTop = size.height * 0.44f
            val needleBottom = size.height * 0.86f
            drawLine(
                color = ChampagneGold,
                start = Offset(centerX, needleTop),
                end = Offset(centerX, needleBottom),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            val pointerPath = Path().apply {
                moveTo(centerX, size.height * 0.90f)
                lineTo(centerX - 4.dp.toPx(), size.height * 0.99f)
                lineTo(centerX + 4.dp.toPx(), size.height * 0.99f)
                close()
            }
            drawPath(path = pointerPath, color = ChampagneGold)
        }
    }
}

private fun formatShutterDialLabel(speedNanos: Long): String {
    return if (speedNanos < 1_000_000_000L) {
        "1/${Math.round(1_000_000_000.0 / speedNanos)}"
    } else {
        String.format(Locale.US, "%.1fs", speedNanos / 1_000_000_000.0)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProPeakingTogglePill(
    isEnabled: Boolean,
    color: FocusPeakingColor,
    sensitivity: FocusPeakingSensitivity,
    isPopoverOpen: Boolean,
    onToggle: () -> Unit,
    onOpenOptions: () -> Unit
) {
    val label = stringResource(R.string.pro_assist_peak)
    val stateLabel = if (isEnabled) "On" else "Off"
    val toggleCd = stringResource(R.string.pro_assist_peak_toggle_cd, stateLabel)
    val settingsCd = stringResource(R.string.pro_assist_peak_settings_cd)
    val textColor by animateColorAsState(
        targetValue = if (isEnabled) color.color else StuDOWhite.copy(alpha = 0.88f),
        animationSpec = tween(160),
        label = "peak_pill_text"
    )

    Row(
        modifier = Modifier
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(16.dp),
                cornerRadius = 16.dp,
                isActive = isEnabled || isPopoverOpen,
                accentColor = color.color,
                inactiveTopAlpha = 0.14f,
                inactiveBottomAlpha = 0.34f,
                activeFillAlpha = 0.20f
            )
            .heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .combinedClickable(
                    onClick = onToggle,
                    onLongClick = onOpenOptions
                )
                .padding(start = 11.dp, end = 6.dp, top = 7.dp, bottom = 7.dp)
                .semantics { contentDescription = toggleCd }
                .testTag("pro_peak_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        if (isEnabled) color.color else color.color.copy(alpha = 0.45f)
                    )
            )
            Text(
                text = label,
                color = textColor,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            )
            if (isEnabled) {
                Text(
                    text = sensitivity.shortLabel.uppercase(Locale.US),
                    color = color.color.copy(alpha = 0.82f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = JetBrainsMonoFontFamily
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(14.dp)
                .background(Color.White.copy(alpha = 0.14f))
        )

        Box(
            modifier = Modifier
                .liquidTactileClickable(role = Role.Button, onClick = onOpenOptions)
                .padding(start = 5.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
                .semantics { contentDescription = settingsCd }
                .testTag("pro_peak_chevron"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPopoverOpen) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = if (isPopoverOpen || isEnabled) color.color else StuDOSilverMuted,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProZebraTogglePill(
    isEnabled: Boolean,
    threshold: ZebraThreshold,
    isPopoverOpen: Boolean,
    onToggle: () -> Unit,
    onOpenOptions: () -> Unit
) {
    val label = stringResource(R.string.pro_assist_zebra)
    val stateLabel = if (isEnabled) "On" else "Off"
    val toggleCd = stringResource(R.string.pro_assist_zebra_toggle_cd, stateLabel)
    val settingsCd = stringResource(R.string.pro_assist_zebra_settings_cd)
    val textColor by animateColorAsState(
        targetValue = if (isEnabled) ChampagneGold else StuDOWhite.copy(alpha = 0.88f),
        animationSpec = tween(160),
        label = "zebra_pill_text"
    )

    Row(
        modifier = Modifier
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(16.dp),
                cornerRadius = 16.dp,
                isActive = isEnabled || isPopoverOpen,
                accentColor = ChampagneGold,
                inactiveTopAlpha = 0.14f,
                inactiveBottomAlpha = 0.34f,
                activeFillAlpha = 0.20f
            )
            .heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .combinedClickable(
                    onClick = onToggle,
                    onLongClick = onOpenOptions
                )
                .padding(start = 11.dp, end = 6.dp, top = 7.dp, bottom = 7.dp)
                .semantics { contentDescription = toggleCd }
                .testTag("pro_zebra_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Micro diagonal-stripe emblem for instant Zebra recognition
            Canvas(modifier = Modifier.size(10.dp)) {
                val stripeColor = if (isEnabled) ChampagneGold else StuDOSilver.copy(alpha = 0.72f)
                val sw = 1.4.dp.toPx()
                drawLine(
                    color = stripeColor,
                    start = Offset(0f, size.height * 0.55f),
                    end = Offset(size.width * 0.55f, 0f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = stripeColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, 0f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = stripeColor,
                    start = Offset(size.width * 0.45f, size.height),
                    end = Offset(size.width, size.height * 0.45f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round
                )
            }
            Text(
                text = label,
                color = textColor,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            )
            if (isEnabled) {
                Text(
                    text = threshold.displayName,
                    color = ChampagneGold.copy(alpha = 0.88f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = JetBrainsMonoFontFamily
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(14.dp)
                .background(Color.White.copy(alpha = 0.14f))
        )

        Box(
            modifier = Modifier
                .liquidTactileClickable(role = Role.Button, onClick = onOpenOptions)
                .padding(start = 5.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
                .semantics { contentDescription = settingsCd }
                .testTag("pro_zebra_chevron"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPopoverOpen) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = if (isPopoverOpen || isEnabled) ChampagneGold else StuDOSilverMuted,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun ProAssistPopoverPanel(
    popover: ProAssistPopover,
    peakingColor: FocusPeakingColor,
    peakingSensitivity: FocusPeakingSensitivity,
    zebraThreshold: ZebraThreshold,
    onSelectPeakingColor: (FocusPeakingColor) -> Unit,
    onSelectPeakingSensitivity: (FocusPeakingSensitivity) -> Unit,
    onSelectZebraThreshold: (ZebraThreshold) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                shape = RoundedCornerShape(20.dp),
                cornerRadius = 20.dp,
                topColor = LiquidGlassSurfaceFill,
                bottomColor = GlassObsidianBottom.copy(alpha = 0.56f),
                borderWidth = 1.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f,
                specularSheenAlpha = 0.12f
            )
            .pointerInput(Unit) { detectTapGestures { /* absorb taps inside popover */ } }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("pro_assist_popover")
    ) {
        when (popover) {
            ProAssistPopover.FOCUS_PEAKING -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pro_assist_peak_title),
                        color = StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pro_assist_peak_color),
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FocusPeakingColor.entries.forEach { option ->
                                val isSelected = peakingColor == option
                                Box(
                                    modifier = Modifier
                                        .liquidGlassChipSurface(
                                            shape = RoundedCornerShape(12.dp),
                                            cornerRadius = 12.dp,
                                            isActive = isSelected,
                                            accentColor = option.color,
                                            activeFillAlpha = 0.20f
                                        )
                                        .liquidTactileClickable(role = Role.RadioButton) {
                                            onSelectPeakingColor(option)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                        .testTag("peaking_color_${option.name.lowercase(Locale.US)}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(option.color)
                                        )
                                        Text(
                                            text = option.displayName,
                                            color = if (isSelected) option.color else StuDOWhite.copy(alpha = 0.90f),
                                            fontFamily = PlusJakartaSansFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pro_assist_peak_sensitivity),
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FocusPeakingSensitivity.entries.forEach { option ->
                                val isSelected = peakingSensitivity == option
                                Box(
                                    modifier = Modifier
                                        .liquidGlassChipSurface(
                                            shape = RoundedCornerShape(12.dp),
                                            cornerRadius = 12.dp,
                                            isActive = isSelected,
                                            accentColor = peakingColor.color,
                                            activeFillAlpha = 0.20f
                                        )
                                        .liquidTactileClickable(role = Role.RadioButton) {
                                            onSelectPeakingSensitivity(option)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                        .testTag("peaking_sensitivity_${option.name.lowercase(Locale.US)}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = option.shortLabel,
                                        color = if (isSelected) peakingColor.color else StuDOWhite.copy(alpha = 0.90f),
                                        fontFamily = PlusJakartaSansFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ProAssistPopover.ZEBRA -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pro_assist_zebra_title),
                        color = StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pro_assist_zebra_threshold),
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ZebraThreshold.entries.forEach { option ->
                                val isSelected = zebraThreshold == option
                                Box(
                                    modifier = Modifier
                                        .liquidGlassChipSurface(
                                            shape = RoundedCornerShape(12.dp),
                                            cornerRadius = 12.dp,
                                            isActive = isSelected,
                                            accentColor = ChampagneGold,
                                            activeFillAlpha = 0.20f
                                        )
                                        .liquidTactileClickable(role = Role.RadioButton) {
                                            onSelectZebraThreshold(option)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                        .testTag("zebra_threshold_${option.name.lowercase(Locale.US)}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = option.displayName,
                                        color = if (isSelected) ChampagneGold else StuDOWhite.copy(alpha = 0.90f),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ProAssistPopover.NONE -> {}
        }
    }
}

@Composable
private fun ProTabCell(
    title: String,
    value: String,
    isActive: Boolean,
    isModified: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cellShape = RoundedCornerShape(15.dp)
    Box(
        modifier = modifier
            .clip(cellShape)
            .then(
                if (isActive) {
                    Modifier.liquidGlassChipSurface(
                        shape = cellShape,
                        cornerRadius = 15.dp,
                        isActive = true,
                        accentColor = ChampagneGold,
                        activeFillAlpha = 0.20f
                    )
                } else {
                    Modifier
                }
            )
            .liquidTactileClickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = if (isActive) ChampagneGold else StuDOSilverMuted,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = value,
                color = if (isModified || isActive) ChampagneGold else StuDOWhite.copy(alpha = 0.94f),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = if (isModified || isActive) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ProValuePill(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val hasNumericOrTechnical = label.any { it.isDigit() }
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.38f)
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(12.dp),
                cornerRadius = 12.dp,
                isActive = isSelected && enabled,
                accentColor = ChampagneGold,
                activeFillAlpha = 0.20f
            )
            .liquidTactileClickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isSelected && enabled) ChampagneGold else StuDOWhite.copy(alpha = 0.92f),
            fontFamily = if (hasNumericOrTechnical) JetBrainsMonoFontFamily else PlusJakartaSansFontFamily,
            fontSize = 10.5.sp,
            fontWeight = if (isSelected && enabled) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

