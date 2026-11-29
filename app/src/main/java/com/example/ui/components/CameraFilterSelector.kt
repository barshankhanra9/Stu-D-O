package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CameraFilter
import com.example.model.CameraFilterCategory
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SettingsCategoryHeaderStyle
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite

@Composable
fun CameraFilterSelector(
    selectedFilter: CameraFilter,
    onSelectFilter: (CameraFilter) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf(CameraFilterCategory.ALL) }

    val visibleFilters = remember(selectedCategory) {
        if (selectedCategory == CameraFilterCategory.ALL) {
            CameraFilter.entries
        } else {
            listOf(CameraFilter.NATURAL) + CameraFilter.entries.filter { it.category == selectedCategory }
        }
    }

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
            .pointerInput(Unit) { detectTapGestures { /* absorb inside panel taps */ } }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("camera_filter_selector")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Header Row: Title, Active Preset & Close / Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Filters",
                        tint = ChampagneGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "PRO FILM LUTS",
                        style = SettingsCategoryHeaderStyle.copy(color = StuDOWhite)
                    )
                    Text(
                        text = "• ${selectedFilter.displayName.uppercase()}",
                        color = if (selectedFilter == CameraFilter.NATURAL) StuDOSilver else selectedFilter.tintColor,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selectedFilter != CameraFilter.NATURAL) {
                        Box(
                            modifier = Modifier
                                .liquidGlassChipSurface(
                                    shape = RoundedCornerShape(10.dp),
                                    cornerRadius = 10.dp,
                                    accentColor = StuDOSilver
                                )
                                .liquidTactileClickable(role = Role.Button) {
                                    onSelectFilter(CameraFilter.NATURAL)
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .testTag("filter_reset_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "RESET",
                                color = StuDOSilver,
                                fontFamily = PlusJakartaSansFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .liquidGlassChipSurface(
                                shape = CircleShape,
                                cornerRadius = 12.dp
                            )
                            .liquidTactileClickable(role = Role.Button, onClick = onClose),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Filters",
                            tint = StuDOSilver,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Category Pills Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraFilterCategory.entries.forEach { category ->
                    val isSelected = category == selectedCategory
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(10.dp),
                                cornerRadius = 10.dp,
                                isActive = isSelected,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.20f
                            )
                            .liquidTactileClickable(role = Role.Tab) {
                                selectedCategory = category
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("filter_category_${category.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = category.title.uppercase(),
                            color = if (isSelected) ChampagneGold else StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 9.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.7.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            // Horizontal Filter Chips with Dual-Tone Color Swatch Orbs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                visibleFilters.forEach { filter ->
                    val isSelected = filter == selectedFilter
                    val swatchBrush = remember(filter) {
                        Brush.linearGradient(listOf(filter.tintColor, filter.secondaryTintColor))
                    }

                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                isActive = isSelected,
                                accentColor = filter.tintColor,
                                activeFillAlpha = 0.20f
                            )
                            .liquidTactileClickable(role = Role.RadioButton) {
                                onSelectFilter(filter)
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("filter_option_${filter.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(swatchBrush)
                                    .border(
                                        width = if (isSelected) 1.dp else 0.6.dp,
                                        color = if (isSelected) StuDOWhite else Color.White.copy(alpha = 0.45f),
                                        shape = CircleShape
                                    )
                            )
                            Column {
                                Text(
                                    text = filter.displayName,
                                    color = if (isSelected) StuDOWhite else StuDOSilver,
                                    fontFamily = PlusJakartaSansFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                                Text(
                                    text = filter.subtitle,
                                    color = if (isSelected) filter.tintColor else StuDOSilverMuted,
                                    fontFamily = PlusJakartaSansFontFamily,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

