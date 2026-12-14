package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CapturePriority
import com.example.model.CaptureTimer
import com.example.model.GridOption
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SettingsCategoryHeaderStyle
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOWhite

@Composable
fun CameraQuickSettingsDrawer(
    uiState: CameraUiState,
    onSelectTimer: (CaptureTimer) -> Unit,
    onSelectGrid: (GridOption) -> Unit,
    onToggleLevel: () -> Unit,
    onToggleShutterSound: () -> Unit,
    onSelectCapturePriority: (CapturePriority) -> Unit = {},
    onToggleHdr: () -> Unit = {},
    onSetCustomTimerSeconds: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCustomTimerDialog by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                shape = RoundedCornerShape(22.dp),
                cornerRadius = 22.dp,
                topColor = LiquidGlassSurfaceFill,
                bottomColor = GlassObsidianBottom.copy(alpha = 0.66f),
                borderWidth = 1.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.06f,
                specularSheenAlpha = 0.12f
            )
            .pointerInput(Unit) { detectTapGestures { /* absorb inside drawer taps */ } }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("camera_quick_settings_drawer")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Timer Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StuDOGlyphIcon(
                        glyph = StuDOSettingGlyph.CAPTURE_TIMER,
                        tint = if (uiState.selectedTimer != CaptureTimer.OFF) ChampagneGold else StuDOSilver,
                        size = 15.dp,
                        contentDescription = "Timer"
                    )
                    Text(
                        text = "TIMER",
                        style = SettingsCategoryHeaderStyle.copy(color = StuDOSilver)
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CaptureTimer.entries.forEach { timer ->
                        val isSelected = timer == uiState.selectedTimer
                        val chipLabel = if (timer == CaptureTimer.CUSTOM) {
                            if (isSelected) CaptureTimer.formatDuration(uiState.customTimerSeconds) else timer.displayName
                        } else {
                            timer.displayName
                        }
                        val isNumericBadge = chipLabel.any { it.isDigit() }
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
                                    if (timer == CaptureTimer.CUSTOM && isSelected) {
                                        showCustomTimerDialog = true
                                    } else {
                                        onSelectTimer(timer)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("timer_option_${timer.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = chipLabel,
                                    color = if (isSelected) ChampagneGold else StuDOWhite.copy(alpha = 0.90f),
                                    fontFamily = if (isNumericBadge) JetBrainsMonoFontFamily else PlusJakartaSansFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                                if (timer == CaptureTimer.CUSTOM) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit custom timer",
                                        tint = if (isSelected) ChampagneGold else StuDOSilver,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.selectedTimer == CaptureTimer.CUSTOM,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                CustomTimerInlineAdjuster(
                    customSeconds = uiState.customTimerSeconds,
                    onCustomSecondsChanged = onSetCustomTimerSeconds,
                    onOpenExactInputDialog = { showCustomTimerDialog = true },
                    tagPrefix = "drawer_custom_timer"
                )
            }

            // Row 2: Grid Framing Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StuDOGlyphIcon(
                        glyph = StuDOSettingGlyph.FRAMING_GRID,
                        tint = if (uiState.selectedGrid != GridOption.OFF) ChampagneGold else StuDOSilver,
                        size = 15.dp,
                        contentDescription = "Grid framing"
                    )
                    Text(
                        text = "GRID",
                        style = SettingsCategoryHeaderStyle.copy(color = StuDOSilver)
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.Start),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GridOption.entries.forEach { grid ->
                        val isSelected = grid == uiState.selectedGrid
                        val isRatioOrNumber = grid.shortLabel.any { it.isDigit() }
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
                                    onSelectGrid(grid)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("grid_option_${grid.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = grid.shortLabel,
                                color = if (isSelected) ChampagneGold else StuDOWhite.copy(alpha = 0.90f),
                                fontFamily = if (isRatioOrNumber) JetBrainsMonoFontFamily else PlusJakartaSansFontFamily,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Row 3: Capture Strategy & Engine Priority (Sliding Liquid Pill, strictly exclusive to PHOTO mode)
            if (uiState.cameraMode == CameraMode.PHOTO) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StuDOGlyphIcon(
                            glyph = StuDOSettingGlyph.CAPTURE_PRIORITY,
                            tint = ChampagneGold,
                            size = 15.dp,
                            contentDescription = "Capture Priority"
                        )
                        Text(
                            text = "PRIORITY",
                            style = SettingsCategoryHeaderStyle.copy(color = StuDOSilver)
                        )
                    }

                    SlidingLiquidPillSelector(
                        options = CapturePriority.entries.toList(),
                        selectedOption = uiState.capturePriority,
                        labelProvider = { it.shortLabel },
                        onSelect = onSelectCapturePriority,
                        useMonospace = false,
                        accentColor = ChampagneGold,
                        fontSize = 11.sp,
                        trackCornerRadius = 15.dp,
                        pillHeight = 28.dp,
                        itemTagProvider = { "priority_option_${it.name.lowercase()}" },
                        modifier = Modifier.width(172.dp)
                    )
                }
            }

            // Row 4: Quick Toggles (Level Indicator, Shutter Sound, and PHOTO-only HDR)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickToggleChip(
                    glyph = StuDOSettingGlyph.HORIZON_LEVEL,
                    label = "LEVEL",
                    isActive = uiState.isLevelIndicatorEnabled,
                    onClick = onToggleLevel,
                    testTag = "toggle_level_button"
                )

                QuickToggleChip(
                    glyph = StuDOSettingGlyph.SHUTTER_SOUND,
                    label = "SOUND",
                    isActive = uiState.isShutterSoundEnabled,
                    onClick = onToggleShutterSound,
                    testTag = "toggle_sound_button"
                )

                if (uiState.cameraMode == CameraMode.PHOTO) {
                    QuickToggleChip(
                        glyph = StuDOSettingGlyph.HDR,
                        label = "HDR",
                        isActive = uiState.isHdrEnabled,
                        onClick = onToggleHdr,
                        testTag = "quick_settings_hdr_toggle"
                    )
                }
            }
        }
    }

    if (showCustomTimerDialog) {
        CustomTimerPickerDialog(
            initialSeconds = uiState.customTimerSeconds,
            onConfirmSeconds = { seconds ->
                onSetCustomTimerSeconds(seconds)
                showCustomTimerDialog = false
            },
            onDismiss = { showCustomTimerDialog = false }
        )
    }
}

@Composable
private fun QuickToggleChip(
    glyph: StuDOSettingGlyph,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(12.dp),
                cornerRadius = 12.dp,
                isActive = isActive,
                accentColor = ChampagneGold,
                activeFillAlpha = 0.20f
            )
            .liquidTactileClickable(role = Role.Switch, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StuDOGlyphIcon(
                glyph = glyph,
                tint = if (isActive) ChampagneGold else StuDOSilver,
                size = 14.dp,
                contentDescription = label
            )
            Text(
                text = label,
                color = if (isActive) ChampagneGold else StuDOSilver,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

