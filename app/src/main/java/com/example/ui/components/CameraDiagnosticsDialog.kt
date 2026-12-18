package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CameraCapabilityDetector
import com.example.data.CameraSensorCapability
import com.example.data.DiagnosticPillStatus
import com.example.data.DiagnosticsDashboardData
import com.example.data.FeatureHealthRow
import com.example.data.LensExtensionSupport
import com.example.data.ResolutionCaptureRecord
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOBlack
import com.example.ui.theme.StuDOWhite
import java.util.Locale

private val LiquidCardFill = Color(0xB816161A) // rgba(22, 22, 26, 0.72)
private val LiquidCardInnerFill = Color(0x88101014)
private val LiquidCardBorderTop = Color.White.copy(alpha = 0.16f)
private val LiquidCardBorderBottom = Color.White.copy(alpha = 0.04f)
private val DiagnosticsEyebrowSilver = Color.White.copy(alpha = 0.55f)
private val DiagnosticsDividerColor = Color.White.copy(alpha = 0.09f)

private val StatusEmerald = Color(0xFF34C759)
private val StatusChampagne = Color(0xFFE2B144)
private val StatusCoralRed = Color(0xFFFF4D4D)

private fun statusColorFor(status: DiagnosticPillStatus): Color = when (status) {
    DiagnosticPillStatus.NATIVE_HARDWARE,
    DiagnosticPillStatus.SUPPORTED -> StatusEmerald
    DiagnosticPillStatus.FALLBACK_ACTIVE -> StatusChampagne
    DiagnosticPillStatus.UNSUPPORTED -> StatusCoralRed
}

private fun Modifier.diagnosticsLiquidGlassCard(
    cornerRadius: Dp = 20.dp,
    fillColor: Color = LiquidCardFill,
    topBorderColor: Color = LiquidCardBorderTop,
    bottomBorderColor: Color = LiquidCardBorderBottom
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            val cr = CornerRadius(radiusPx, radiusPx)
            val strokePx = 1.dp.toPx()

            val fillBrush = Brush.verticalGradient(
                colors = listOf(
                    fillColor,
                    fillColor.copy(alpha = (fillColor.alpha + 0.08f).coerceAtMost(0.92f))
                ),
                startY = 0f,
                endY = size.height
            )
            val sheenBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.06f),
                    0.35f to Color.White.copy(alpha = 0.015f),
                    1.0f to Color.Transparent
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height * 0.55f)
            )
            val borderBrush = Brush.verticalGradient(
                colors = listOf(topBorderColor, bottomBorderColor),
                startY = 0f,
                endY = size.height
            )

            onDrawBehind {
                drawRoundRect(brush = fillBrush, cornerRadius = cr)
                drawRoundRect(brush = sheenBrush, cornerRadius = cr)
                drawRoundRect(
                    brush = borderBrush,
                    topLeft = Offset(strokePx / 2f, strokePx / 2f),
                    size = androidx.compose.ui.geometry.Size(
                        (size.width - strokePx).coerceAtLeast(0f),
                        (size.height - strokePx).coerceAtLeast(0f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = strokePx)
                )
            }
        }
}

private fun monoTabularStyle(
    fontSizeSp: Float = 12f,
    fontWeight: FontWeight = FontWeight.Medium,
    color: Color = StuDOWhite
): TextStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = fontSizeSp.sp,
    fontWeight = fontWeight,
    color = color,
    fontFeatureSettings = "tnum"
)

@Composable
fun CameraDiagnosticsDialog(
    reportText: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dashboardData: DiagnosticsDashboardData? = null,
    isProbing: Boolean = false
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val view = LocalView.current
    var isCopied by remember { mutableStateOf(false) }

    val resolvedData = remember(dashboardData, context) {
        dashboardData ?: CameraCapabilityDetector(context).buildImmediateDashboardSnapshot()
    }
    val effectiveReport = remember(reportText, resolvedData.plainTextReport) {
        reportText.ifBlank { resolvedData.plainTextReport }
    }

    val cameras = resolvedData.cameras
    var selectedCameraId by rememberSaveable(cameras.map { it.cameraId }) {
        mutableStateOf(
            resolvedData.activeCameraId
                ?: cameras.firstOrNull()?.cameraId
                ?: ""
        )
    }
    val inspectedCamera = remember(cameras, selectedCameraId) {
        cameras.firstOrNull { it.cameraId == selectedCameraId } ?: cameras.firstOrNull()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StuDOBlack)
            .testTag("diagnostics_dashboard_root")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Sticky Header matching Settings Screen
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    StuDOLogo(
                        size = 28.dp,
                        isDarkTheme = true,
                        contentDescription = "StuDO Logo"
                    )
                    Column {
                        Text(
                            text = "CAMERA DIAGNOSTICS",
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isProbing) {
                                "Dynamic HAL & Fallback Telemetry • Probing..."
                            } else {
                                "Dynamic HAL & Fallback Telemetry"
                            },
                            color = DiagnosticsEyebrowSilver,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 48dp accessible touch target wrapping crisp 36dp frosted circular button
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .liquidTactileClickable(role = Role.Button, onClick = onDismiss)
                        .testTag("diagnostics_close_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .liquidGlassChipSurface(
                                shape = CircleShape,
                                cornerRadius = 18.dp,
                                isActive = false
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close diagnostics",
                            tint = StuDOWhite,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                color = DiagnosticsDividerColor,
                thickness = 0.8.dp
            )

            // Main Telemetry Scrollable Dashboard
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("diagnostics_lazy_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Dynamic Device & Core Engine Overview Card
                item(key = "device_overview") {
                    DeviceAndEngineOverviewCard(
                        data = resolvedData,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                    )
                }

                // 2. Dynamic Feature Health & Active Fallback Matrix Card
                item(key = "feature_health_matrix") {
                    FeatureHealthMatrixCard(
                        rows = resolvedData.featureHealthMatrix,
                        motionSensors = resolvedData.motionSensors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                    )
                }

                // 3. Dynamic Per-Lens Hardware Inspector Card
                item(key = "per_lens_inspector") {
                    PerLensHardwareInspectorCard(
                        cameras = cameras,
                        selectedCamera = inspectedCamera,
                        lensExtensionMap = resolvedData.lensExtensionMap,
                        captureVerificationMap = resolvedData.captureVerificationMap,
                        onSelectCameraId = { selectedCameraId = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                    )
                }

                // 4. Physical Shutter Verification Log Cards
                item(key = "shutter_verification_log") {
                    ShutterVerificationLogSection(
                        records = resolvedData.shutterRecords,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                    )
                }
            }

            // Sticky Bottom Export Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                StuDOBlack.copy(alpha = 0.0f),
                                StuDOBlack.copy(alpha = 0.92f),
                                StuDOBlack
                            )
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                val buttonContainer by animateColorAsState(
                    targetValue = if (isCopied) StatusEmerald else ChampagneGold,
                    animationSpec = tween(180),
                    label = "copy_report_bg"
                )
                Button(
                    onClick = {
                        try {
                            val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                HapticFeedbackConstants.CLOCK_TICK
                            } else {
                                HapticFeedbackConstants.KEYBOARD_TAP
                            }
                            view.performHapticFeedback(constant)
                        } catch (_: Throwable) {}
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = ClipData.newPlainText("StuDO Camera Diagnostics", effectiveReport)
                        clipboard.setPrimaryClip(clip)
                        isCopied = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .height(50.dp)
                        .testTag("diagnostics_copy_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = buttonContainer,
                        contentColor = StuDOBlack
                    ),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "Copy diagnostic report",
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isCopied) "DIAGNOSTIC REPORT COPIED" else "COPY DIAGNOSTIC REPORT",
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsSectionCard(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    eyebrowTint: Color = ChampagneGold,
    trailingBadge: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .diagnosticsLiquidGlassCard(cornerRadius = 20.dp)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = eyebrow.uppercase(Locale.US),
                    color = eyebrowTint,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Text(
                    text = title,
                    color = StuDOWhite,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (trailingBadge != null) {
                Spacer(modifier = Modifier.size(8.dp))
                trailingBadge()
            }
        }
        content()
    }
}

@Composable
private fun DiagnosticStatusPill(
    label: String,
    status: DiagnosticPillStatus,
    modifier: Modifier = Modifier
) {
    val accent = statusColorFor(status)
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(accent.copy(alpha = 0.14f))
            .border(width = 1.dp, color = accent.copy(alpha = 0.58f), shape = shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = monoTabularStyle(
                fontSizeSp = 9.5f,
                fontWeight = FontWeight.Bold,
                color = accent
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceAndEngineOverviewCard(
    data: DiagnosticsDashboardData,
    modifier: Modifier = Modifier
) {
    val dev = data.deviceOverview
    DiagnosticsSectionCard(
        eyebrow = "HARDWARE & RUNTIME OVERVIEW",
        title = "${dev.manufacturer} ${dev.model}".trim(),
        modifier = modifier.testTag("diagnostics_device_overview_card"),
        trailingBadge = {
            DiagnosticStatusPill(
                label = "${dev.totalLogicalCameras} CAMERAS",
                status = if (dev.totalLogicalCameras > 0) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.UNSUPPORTED
            )
        }
    ) {
        // 2-Column Telemetry Grid
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .diagnosticsLiquidGlassCard(
                    cornerRadius = 14.dp,
                    fillColor = LiquidCardInnerFill
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TelemetryGridRow(
                leftLabel = "DEVICE / CODE",
                leftValue = dev.device,
                rightLabel = "SOC / HARDWARE",
                rightValue = dev.hardware
            )
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.7.dp)
            TelemetryGridRow(
                leftLabel = "ANDROID OS",
                leftValue = "Android ${dev.androidRelease} (API ${dev.sdkInt})",
                rightLabel = "CAMERA TOPOLOGY",
                rightValue = "${dev.totalLogicalCameras} Logical • ${dev.totalPhysicalCameras} Physical IDs"
            )
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.7.dp)
            TelemetryGridRow(
                leftLabel = "OEM ISP ENGINE",
                leftValue = dev.activeOemEngineName,
                rightLabel = "HAL IDS PROBED",
                rightValue = if (dev.cameraIds.isEmpty()) "None" else dev.cameraIds.joinToString(", ") { "#$it" }
            )
        }

        Text(
            text = "CORE ENGINE RUNTIME PROBE",
            color = DiagnosticsEyebrowSilver,
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            dev.coreEngines.forEach { engine ->
                val accent = statusColorFor(engine.status)
                Column(
                    modifier = Modifier
                        .diagnosticsLiquidGlassCard(
                            cornerRadius = 14.dp,
                            fillColor = LiquidCardInnerFill,
                            topBorderColor = accent.copy(alpha = 0.35f)
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("diagnostics_engine_${engine.name.lowercase(Locale.US).replace(' ', '_')}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = engine.name,
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        DiagnosticStatusPill(
                            label = engine.pillLabel,
                            status = engine.status
                        )
                    }
                    Text(
                        text = engine.detail,
                        color = DiagnosticsEyebrowSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryGridRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TelemetryKeyValueCell(
            label = leftLabel,
            value = leftValue,
            modifier = Modifier.weight(1f)
        )
        TelemetryKeyValueCell(
            label = rightLabel,
            value = rightValue,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TelemetryKeyValueCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = DiagnosticsEyebrowSilver,
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.1.sp
        )
        Text(
            text = value,
            style = monoTabularStyle(fontSizeSp = 12f, fontWeight = FontWeight.SemiBold, color = StuDOWhite),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeatureHealthMatrixCard(
    rows: List<FeatureHealthRow>,
    motionSensors: com.example.data.MotionSensorTelemetry,
    modifier: Modifier = Modifier
) {
    DiagnosticsSectionCard(
        eyebrow = "PIPELINE & FALLBACK MATRIX",
        title = "Feature Health & Active Pipelines",
        modifier = modifier.testTag("diagnostics_feature_matrix_card")
    ) {
        rows.forEachIndexed { idx, row ->
            if (idx > 0) {
                HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.75.dp)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .testTag("diagnostics_feature_${row.id}"),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.title,
                        color = StuDOWhite,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    DiagnosticStatusPill(
                        label = row.pillLabel,
                        status = row.status
                    )
                }
                Text(
                    text = row.explanation,
                    color = Color.White.copy(alpha = 0.74f),
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                if (row.subFlags.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.subFlags.forEach { flag ->
                            val chipColor = if (flag.isSupported) StatusEmerald else StatusCoralRed
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(chipColor.copy(alpha = 0.11f))
                                    .border(0.8.dp, chipColor.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${flag.label}: ${flag.detail}",
                                    style = monoTabularStyle(
                                        fontSizeSp = 10f,
                                        fontWeight = FontWeight.Medium,
                                        color = chipColor
                                    )
                                )
                            }
                        }
                    }
                }
                if (row.id == "panorama_sensors" && motionSensors.sensors.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        motionSensors.sensors.forEach { sensor ->
                            val chipColor = if (sensor.isAvailable) StatusEmerald else Color.White.copy(alpha = 0.35f)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(chipColor.copy(alpha = if (sensor.isAvailable) 0.10f else 0.05f))
                                    .border(
                                        0.8.dp,
                                        chipColor.copy(alpha = if (sensor.isAvailable) 0.42f else 0.18f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${sensor.sensorTypeName.removePrefix("TYPE_")}: ${if (sensor.isAvailable) "OK" else "MISSING"}",
                                    style = monoTabularStyle(
                                        fontSizeSp = 10f,
                                        fontWeight = FontWeight.Medium,
                                        color = chipColor
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerLensHardwareInspectorCard(
    cameras: List<CameraSensorCapability>,
    selectedCamera: CameraSensorCapability?,
    lensExtensionMap: Map<String, LensExtensionSupport>,
    captureVerificationMap: Map<String, com.example.data.CaptureTestResult>,
    onSelectCameraId: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    DiagnosticsSectionCard(
        eyebrow = "CAMERA2 HAL3 TELEMETRY",
        title = "Per-Lens Hardware Inspector",
        modifier = modifier.testTag("diagnostics_lens_inspector_card"),
        trailingBadge = {
            if (selectedCamera != null) {
                DiagnosticStatusPill(
                    label = selectedCamera.hardwareLevel,
                    status = when (selectedCamera.hardwareLevel) {
                        "LEVEL_3", "FULL" -> DiagnosticPillStatus.NATIVE_HARDWARE
                        "LIMITED", "EXTERNAL" -> DiagnosticPillStatus.FALLBACK_ACTIVE
                        else -> DiagnosticPillStatus.UNSUPPORTED
                    }
                )
            }
        }
    ) {
        if (cameras.isEmpty()) {
            Text(
                text = "No accessible Camera2 sensors reported by CameraManager.",
                color = DiagnosticsEyebrowSilver,
                fontFamily = PlusJakartaSansFontFamily,
                fontSize = 12.sp
            )
            return@DiagnosticsSectionCard
        }

        // Segmented Frosted Liquid Glass Lens Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("diagnostics_lens_switcher"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            cameras.forEach { cam ->
                val isSelected = cam.cameraId == selectedCamera?.cameraId
                val shortFacing = when {
                    cam.facing.contains("Back", ignoreCase = true) -> "BACK"
                    cam.facing.contains("Front", ignoreCase = true) -> "FRONT"
                    else -> cam.facing.uppercase(Locale.US)
                }
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Tab) { onSelectCameraId(cam.cameraId) }
                        .testTag("diagnostics_lens_tab_${cam.cameraId}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(13.dp),
                                cornerRadius = 13.dp,
                                isActive = isSelected,
                                accentColor = ChampagneGold
                            )
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "CAMERA ${cam.cameraId} • $shortFacing",
                            style = monoTabularStyle(
                                fontSizeSp = 11f,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) ChampagneGold else StuDOWhite.copy(alpha = 0.86f)
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        if (selectedCamera == null) return@DiagnosticsSectionCard

        val cam = selectedCamera
        val ext = lensExtensionMap[cam.cameraId]
        val verify = captureVerificationMap[cam.cameraId]

        // Optics & Sensor Subsection
        InspectorSubSection(title = "OPTICS & SENSOR") {
            val focalStr = if (cam.availableFocalLengths.isNotEmpty()) {
                cam.availableFocalLengths.joinToString(", ") {
                    String.format(Locale.US, "%.2f mm", it)
                }
            } else "N/A"
            val apertureStr = if (cam.availableApertures.isNotEmpty()) {
                cam.availableApertures.joinToString(", ") { String.format(Locale.US, "f/%.2f", it) }
            } else "N/A"
            val physStr = cam.sensorPhysicalSizeMm?.let {
                String.format(Locale.US, "%.2f × %.2f mm", it.width, it.height)
            } ?: "N/A"
            val pixelArrStr = cam.pixelArraySize?.let {
                val mp = (it.width.toDouble() * it.height.toDouble()) / 1_000_000.0
                "${it.width}×${it.height} (${String.format(Locale.US, "%.1f", mp)}MP)"
            } ?: "N/A"
            val activeArrStr = cam.activeArraySize?.let {
                val w = it.width()
                val h = it.height()
                val mp = (w.toDouble() * h.toDouble()) / 1_000_000.0
                "${w}×${h} (${String.format(Locale.US, "%.1f", mp)}MP)"
            } ?: "N/A"
            val zoomStr = cam.zoomRatioRange?.let {
                String.format(Locale.US, "%.2fx – %.1fx", it.lower, it.upper)
            } ?: String.format(Locale.US, "1.0x – %.1fx (Digital)", cam.maxDigitalZoom)

            TelemetryGridRow("FACING", cam.facing, "FOCAL LENGTHS", focalStr)
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
            TelemetryGridRow("APERTURE", apertureStr, "PHYSICAL SENSOR", physStr)
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
            TelemetryGridRow("PIXEL ARRAY", pixelArrStr, "ACTIVE ARRAY", activeArrStr)
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
            TelemetryGridRow(
                "ZOOM RATIO RANGE",
                zoomStr,
                "HARDWARE VERIFY",
                when {
                    verify == null -> "Pending shutter"
                    verify.isSuccess -> "VERIFIED"
                    else -> "FAILED"
                }
            )
        }

        // Live Pro Sensor Bounds Subsection
        InspectorSubSection(title = "LIVE PRO SENSOR BOUNDS") {
            val pro = cam.proCapabilities
            val isoStr = if (cam.hasIsoRange) "ISO ${pro.minIso} – ${pro.maxIso}" else "Auto / Locked"
            val shutterStr = if (cam.hasExposureTimeRange) {
                "${formatExposureNs(pro.minShutterNanos)} – ${formatExposureNs(pro.maxShutterNanos)}"
            } else {
                "Auto / Locked"
            }
            val focusStr = if (cam.minimumFocusDistance > 0f) {
                val minCm = (100f / cam.minimumFocusDistance)
                String.format(Locale.US, "0 – %.2fD (~%.1f cm)", cam.minimumFocusDistance, minCm)
            } else {
                "0.0D (Fixed Focus)"
            }
            val evStr = if (cam.hasAeCompensationRange) {
                String.format(Locale.US, "[%d .. +%d] step %.2f EV", pro.minEv, pro.maxEv, pro.evStep)
            } else {
                "Unsupported"
            }

            TelemetryGridRow("SENSITIVITY (ISO)", isoStr, "EXPOSURE TIME", shutterStr)
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
            TelemetryGridRow("MIN FOCUS DIST", focusStr, "EV COMPENSATION", evStr)
        }

        // Video, Stabilization & CameraX Extensions Subsection
        InspectorSubSection(title = "VIDEO, STABILIZATION & EXTENSIONS") {
            val oisStr = if (cam.isOisSupported) "OIS ON" else "Unavailable"
            val eisStr = if (cam.isVideoStabilizationSupported) {
                cam.eisModesList.filter { it != "OFF" }.ifEmpty { listOf("EIS ON") }.joinToString(", ")
            } else {
                "Unavailable"
            }
            val highSpeedStr = if (cam.highSpeedVideoSizes.isNotEmpty() || cam.supportedSlowMotionFps.any { it >= 120 }) {
                cam.supportedSlowMotionFps.joinToString("/") { "${it}fps" }
            } else {
                "60fps Fallback (No >120fps HS)"
            }
            val videoQualStr = if (cam.supportedVideoQualities.isNotEmpty()) {
                cam.supportedVideoQualities.joinToString(", ") { it.shortLabel }
            } else {
                "Unavailable"
            }

            TelemetryGridRow("OPTICAL STAB (OIS)", oisStr, "VIDEO STAB (EIS)", eisStr)
            HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
            TelemetryGridRow("HIGH-SPEED VIDEO", highSpeedStr, "VIDEO QUALITIES", videoQualStr)

            if (ext != null) {
                HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
                val probeSummary = "ZSL=${boolLabel(ext.isZslSupported)} • HDR=${boolLabel(ext.isHdrExtensionAvailable)} • BOKEH=${boolLabel(ext.isBokehExtensionAvailable)} • NIGHT=${boolLabel(ext.isNightExtensionAvailable)}"
                TelemetryKeyValueCell(label = "CAMERAX EXTENSIONS & ZSL", value = probeSummary)
            }
        }

        // Physical Sub-Sensors (if Logical Multi-Camera)
        if (cam.physicalCameras.isNotEmpty()) {
            InspectorSubSection(title = "LOGICAL SUB-SENSORS (${cam.physicalCameras.size})") {
                cam.physicalCameras.forEachIndexed { idx, sub ->
                    if (idx > 0) {
                        HorizontalDivider(color = DiagnosticsDividerColor, thickness = 0.6.dp)
                    }
                    val subFocal = sub.primaryFocalLengthMm?.let { String.format(Locale.US, "%.2fmm", it) } ?: "—"
                    val subAp = sub.availableApertures.firstOrNull()?.let { String.format(Locale.US, "f/%.2f", it) } ?: "—"
                    val subRes = sub.standardJpegSizes.firstOrNull()?.let { "${it.width}×${it.height}" } ?: "—"
                    TelemetryGridRow(
                        "PHYSICAL ID #${sub.physicalId}",
                        "$subFocal • $subAp",
                        "TOP JPEG STREAM",
                        subRes
                    )
                }
            }
        }

        // Supported Output Resolutions (Sorted Highest to Lowest MP)
        InspectorSubSection(title = "SUPPORTED OUTPUT RESOLUTIONS") {
            ResolutionCategoryChips(
                title = "STANDARD JPEG (${cam.standardJpegSizes.size})",
                sizes = cam.standardJpegSizes,
                accentColor = StuDOWhite
            )
            if (cam.highResolutionJpegSizes.isNotEmpty()) {
                ResolutionCategoryChips(
                    title = "HIGH-RES STALL STREAM (${cam.highResolutionJpegSizes.size})",
                    sizes = cam.highResolutionJpegSizes,
                    accentColor = ChampagneGold
                )
            }
            if (cam.maxResolutionJpegSizes.isNotEmpty()) {
                ResolutionCategoryChips(
                    title = "MAX-RESOLUTION HAL MAP (${cam.maxResolutionJpegSizes.size})",
                    sizes = cam.maxResolutionJpegSizes,
                    accentColor = StatusEmerald
                )
            }
            val allRaw = (cam.maxResolutionRawSizes + cam.standardRawSizes)
                .distinctBy { it.width to it.height }
                .sortedByDescending { it.width.toLong() * it.height.toLong() }
            if (allRaw.isNotEmpty()) {
                ResolutionCategoryChips(
                    title = "RAW_SENSOR DNG (${allRaw.size})",
                    sizes = allRaw,
                    accentColor = StatusEmerald
                )
            } else {
                Text(
                    text = "RAW_SENSOR: Not advertised on Camera ${cam.cameraId}",
                    style = monoTabularStyle(fontSizeSp = 10.5f, color = StatusCoralRed.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
private fun InspectorSubSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .diagnosticsLiquidGlassCard(
                cornerRadius = 14.dp,
                fillColor = LiquidCardInnerFill
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(
            text = title,
            color = ChampagneGold,
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp
        )
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResolutionCategoryChips(
    title: String,
    sizes: List<Size>,
    accentColor: Color
) {
    val sorted = remember(sizes) {
        sizes.distinctBy { it.width to it.height }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = DiagnosticsEyebrowSilver,
            fontFamily = PlusJakartaSansFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.1.sp
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sorted.forEach { size ->
                val mp = (size.width.toDouble() * size.height.toDouble()) / 1_000_000.0
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentColor.copy(alpha = 0.08f))
                        .border(0.8.dp, accentColor.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${size.width}×${size.height} • ${String.format(Locale.US, "%.1f", mp)}MP",
                        style = monoTabularStyle(
                            fontSizeSp = 10.5f,
                            fontWeight = FontWeight.Medium,
                            color = accentColor.copy(alpha = 0.95f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterVerificationLogSection(
    records: List<ResolutionCaptureRecord>,
    modifier: Modifier = Modifier
) {
    DiagnosticsSectionCard(
        eyebrow = "SESSION TELEMETRY",
        title = "Physical Shutter Verification Log",
        modifier = modifier.testTag("diagnostics_shutter_log_card"),
        trailingBadge = {
            DiagnosticStatusPill(
                label = "${records.size} VERIFIED",
                status = if (records.isNotEmpty()) DiagnosticPillStatus.SUPPORTED else DiagnosticPillStatus.FALLBACK_ACTIVE
            )
        }
    ) {
        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .diagnosticsLiquidGlassCard(
                        cornerRadius = 14.dp,
                        fillColor = LiquidCardInnerFill
                    )
                    .padding(14.dp)
            ) {
                Text(
                    text = "No physical shutter captures recorded yet in this session. Capture a photo to verify configured vs. actual saved dimensions, file size, and active pipeline.",
                    color = DiagnosticsEyebrowSilver,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                records.reversed().forEachIndexed { idx, rec ->
                    val status = when {
                        !rec.isSuccess -> DiagnosticPillStatus.UNSUPPORTED
                        rec.fallbackDetails != null -> DiagnosticPillStatus.FALLBACK_ACTIVE
                        else -> DiagnosticPillStatus.SUPPORTED
                    }
                    val pillText = when {
                        !rec.isSuccess -> "FAILED"
                        rec.fallbackDetails != null -> "FALLBACK"
                        else -> "VERIFIED"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .diagnosticsLiquidGlassCard(
                                cornerRadius = 14.dp,
                                fillColor = LiquidCardInnerFill,
                                topBorderColor = statusColorFor(status).copy(alpha = 0.35f)
                            )
                            .padding(12.dp)
                            .testTag("diagnostics_shutter_record_$idx"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CAPTURE #${records.size - idx} • ${rec.selectedResolutionName}",
                                color = StuDOWhite,
                                fontFamily = PlusJakartaSansFontFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            DiagnosticStatusPill(label = pillText, status = status)
                        }
                        TelemetryGridRow(
                            leftLabel = "CONFIGURED",
                            leftValue = rec.configuredSize?.let { "${it.width}×${it.height}" } ?: "Auto",
                            rightLabel = "ACTUAL SAVED",
                            rightValue = "${rec.savedWidth}×${rec.savedHeight} (${String.format(Locale.US, "%.2f", rec.savedMegapixels)}MP)"
                        )
                        TelemetryGridRow(
                            leftLabel = "FILE SIZE",
                            leftValue = String.format(Locale.US, "%.2f MB", rec.fileSizeBytes / (1024.0 * 1024.0)),
                            rightLabel = "PIPELINE",
                            rightValue = rec.capturePath
                        )
                        if (!rec.fallbackDetails.isNullOrBlank()) {
                            Text(
                                text = "Fallback: ${rec.fallbackDetails}",
                                style = monoTabularStyle(
                                    fontSizeSp = 10.5f,
                                    fontWeight = FontWeight.Medium,
                                    color = ChampagneGold
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatExposureNs(nanos: Long): String {
    if (nanos <= 0L) return "0s"
    val seconds = nanos / 1_000_000_000.0
    return if (seconds >= 0.4) {
        String.format(Locale.US, "%.2fs", seconds)
    } else {
        val denom = (1_000_000_000.0 / nanos).toInt().coerceAtLeast(1)
        "1/${denom}s"
    }
}

private fun boolLabel(value: Boolean?): String = when (value) {
    true -> "YES"
    false -> "NO"
    null -> "N/A"
}
