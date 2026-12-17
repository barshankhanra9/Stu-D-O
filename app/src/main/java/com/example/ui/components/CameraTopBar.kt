package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.model.CameraFilter
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CapturePriority
import com.example.model.CaptureTimer
import com.example.model.FlashMode
import com.example.model.GridOption
import com.example.model.PhotoResolution
import com.example.model.RawCaptureMode
import com.example.model.ScreenFlashMode
import com.example.model.VideoQualityOption
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.GlassObsidianTop
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDOGreen
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import java.util.Locale

@Composable
fun CameraTopBar(
    uiState: CameraUiState,
    onCycleFlash: () -> Unit,
    onOpenSettings: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onToggleQuickSettings: () -> Unit,
    onToggleFilterSelector: () -> Unit,
    onCycleRawMode: () -> Unit = {},
    onToggleHdr: () -> Unit = {},
    onCyclePortraitAperture: (() -> Unit)? = null,
    onCycleVideoQualityAndFps: (() -> Unit)? = null,
    onToggleVideoSettingsPanel: (() -> Unit)? = null,
    onCycleVideoAspectRatio: (() -> Unit)? = null,
    onToggleAudio: (() -> Unit)? = null,
    onToggleVideoStabilization: (() -> Unit)? = null,
    onSelectSlowMotionFps: ((Int) -> Unit)? = null,
    onCycleSlowMotionFps: (() -> Unit)? = null,
    onOpenGallery: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    onTriggerHaptic: () -> Unit = {},
    onBrandCapsuleBoundsChanged: ((Rect) -> Unit)? = null,
    onRightCapsuleBoundsChanged: ((Rect) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showSourceSelector by remember { mutableStateOf(false) }
    var isBrandPressed by remember { mutableStateOf(false) }
    val brandPressScale by animateFloatAsState(
        targetValue = if (isBrandPressed) 0.94f else 1.0f,
        animationSpec = tween(durationMillis = 120),
        label = "brand_capsule_press_scale"
    )

    if (showSourceSelector) {
        CameraSourceSelectorDialog(
            onOpenGallery = onOpenGallery,
            onOpenFiles = onOpenFiles,
            onDismiss = { showSourceSelector = false }
        )
    }

        val nonEssentialAlpha by animateFloatAsState(
            targetValue = if (uiState.isRecordingVideo || uiState.isTimelapseRecording || uiState.isPanoramaCapturing) 0.30f else 1.0f,
            animationSpec = tween(durationMillis = 220),
            label = "top_non_essential_alpha"
        )

        val isAnyActiveRecording = uiState.isRecordingVideo || uiState.isTimelapseRecording
        val leftTopTint by animateColorAsState(
            targetValue = when {
                uiState.isRecordingVideo && uiState.isRecordingPaused -> LiquidGlassTints.pausedTop
                isAnyActiveRecording -> LiquidGlassTints.recordingTop
                else -> LiquidGlassSurfaceFill
            },
            animationSpec = tween(durationMillis = 240),
            label = "left_capsule_top_tint"
        )
        val leftBottomTint by animateColorAsState(
            targetValue = when {
                uiState.isRecordingVideo && uiState.isRecordingPaused -> LiquidGlassTints.pausedBottom
                isAnyActiveRecording -> LiquidGlassTints.recordingBottom
                else -> GlassObsidianBottom.copy(alpha = 0.54f)
            },
            animationSpec = tween(durationMillis = 240),
            label = "left_capsule_bottom_tint"
        )

        Row(
            modifier = modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Glass Capsule: STU•D•O Brand + Contextual Status / Recording Timer
            val canImportFromBrand = !uiState.isRecordingVideo &&
                !uiState.isCapturing &&
                !uiState.isTimelapseRecording &&
                !uiState.isPanoramaCapturing
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .onGloballyPositioned { coords ->
                        onBrandCapsuleBoundsChanged?.invoke(coords.boundsInRoot())
                    }
                    .graphicsLayer {
                        scaleX = brandPressScale
                        scaleY = brandPressScale
                    }
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        cornerRadius = 22.dp,
                        topColor = leftTopTint,
                        bottomColor = leftBottomTint,
                        borderWidth = 1.dp,
                        coolHighlightAlpha = if (isAnyActiveRecording) 0.44f else 0.28f,
                        warmHighlightAlpha = 0.05f,
                        specularSheenAlpha = 0.12f
                    )
                    .drawWithCache {
                        val cr = CornerRadius(22.dp.toPx(), 22.dp.toPx())
                        // Subtle diagonal internal glass reflection sweep
                        val internalGlint = Brush.linearGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.22f to Color.White.copy(alpha = 0.06f),
                                0.36f to ChampagneGold.copy(alpha = 0.04f),
                                0.55f to Color.Transparent
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width * 0.85f, size.height)
                        )
                        onDrawBehind {
                            drawRoundRect(brush = internalGlint, cornerRadius = cr)
                        }
                    }
                    .pointerInput(canImportFromBrand) {
                        detectTapGestures(
                            onPress = {
                                if (canImportFromBrand) {
                                    isBrandPressed = true
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        isBrandPressed = false
                                    }
                                }
                            },
                            onLongPress = {
                                if (canImportFromBrand) {
                                    isBrandPressed = false
                                    onTriggerHaptic()
                                    showSourceSelector = true
                                }
                            }
                        )
                    }
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .semantics {
                        contentDescription = "StuDO brand pill. Long press to open photo from Gallery or Files."
                    }
                    .testTag("top_left_brand_capsule"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (uiState.isRecordingVideo) {
                    ActiveRecordingBadge(
                        isPaused = uiState.isRecordingPaused,
                        durationSeconds = uiState.recordingDurationSeconds
                    )
                    Text(
                        text = if (uiState.cameraMode == CameraMode.SLOW_MOTION) {
                            "${uiState.selectedSlowMotionFps}FPS"
                        } else {
                            "STU•D•O"
                        },
                        color = StuDOWhite.copy(alpha = 0.78f),
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.testTag("app_brand_text")
                    )
                } else if (uiState.isTimelapseRecording) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.testTag("top_timelapse_timer_badge")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StuDORed)
                        )
                        Text(
                            text = uiState.timelapseDurationReadout,
                            color = StuDOWhite,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "STU•D•O",
                        color = StuDOWhite.copy(alpha = 0.96f),
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.2.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("app_brand_text")
                    )

                    if (uiState.cameraMode == CameraMode.PANORAMA ||
                        uiState.cameraMode == CameraMode.TIMELAPSE ||
                        uiState.cameraMode == CameraMode.SPORTS ||
                        uiState.isDualCaptureMode ||
                        uiState.isSpotColorMode
                    ) {
                        val badgeLabel = when {
                            uiState.cameraMode == CameraMode.PANORAMA -> "PANO"
                            uiState.cameraMode == CameraMode.TIMELAPSE -> "${uiState.timelapseIntervalSeconds}S"
                            uiState.cameraMode == CameraMode.SPORTS -> "SPORTS"
                            uiState.isDualCaptureMode -> "DUAL"
                            else -> "SPOT"
                        }
                        val badgeTag = when {
                            uiState.isDualCaptureMode -> "top_dual_badge"
                            uiState.isSpotColorMode -> "top_spot_badge"
                            else -> "top_more_mode_badge"
                        }
                        Box(
                            modifier = Modifier
                                .liquidGlassChipSurface(
                                    shape = RoundedCornerShape(8.dp),
                                    cornerRadius = 8.dp,
                                    isActive = true,
                                    accentColor = ChampagneGold,
                                    activeFillAlpha = 0.20f
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag(badgeTag)
                        ) {
                            Text(
                                text = badgeLabel,
                                color = ChampagneGold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Still-photo badges (PORTRAIT aperture, UHR, RAW/JPEG, HDR, STANDARD/HI-RES) only appear in standard still modes
                    if (!uiState.isVideoSessionMode &&
                        uiState.cameraMode != CameraMode.PANORAMA &&
                        uiState.cameraMode != CameraMode.TIMELAPSE &&
                        uiState.cameraMode != CameraMode.SPORTS &&
                        !uiState.isDualCaptureMode &&
                        !uiState.isSpotColorMode
                    ) {

                if (uiState.cameraMode == CameraMode.PORTRAIT) {
                    val fStopText = com.example.model.PortraitApertureFormatter.formatFStop(uiState.portraitBlurIntensity)
                    val apertureCd = stringResource(R.string.portrait_aperture_cd, fStopText)
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(8.dp),
                                cornerRadius = 8.dp,
                                isActive = true,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.20f
                            )
                            .let { mod ->
                                if (onCyclePortraitAperture != null) {
                                    mod.liquidTactileClickable(
                                        enabled = !uiState.isRecordingVideo && !uiState.isCapturing,
                                        onLongClick = {
                                            if (canImportFromBrand) {
                                                isBrandPressed = false
                                                onTriggerHaptic()
                                                showSourceSelector = true
                                            }
                                        }
                                    ) {
                                        onCyclePortraitAperture()
                                    }
                                } else {
                                    mod
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .semantics { contentDescription = apertureCd }
                            .testTag("top_portrait_aperture_badge")
                    ) {
                        Text(
                            text = fStopText,
                            color = ChampagneGold,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                val isPhotoMode = uiState.cameraMode == CameraMode.PHOTO
                val isPortraitOrNight = uiState.cameraMode == CameraMode.PORTRAIT || uiState.cameraMode == CameraMode.NIGHT
                if (isPhotoMode && uiState.photoResolution == PhotoResolution.ULTRA_RES) {
                    val uhrText = if (uiState.uhrMegapixels > 0.0) {
                        "UHR ${String.format(Locale.US, "%.0f", uiState.uhrMegapixels)}MP"
                    } else {
                        "UHR"
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(8.dp),
                                cornerRadius = 8.dp,
                                isActive = true,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.20f
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = uhrText,
                            color = ChampagneGold,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // In PRO mode show ONLY the interactive JPEG -> RAW -> JPEG+RAW format selector;
                // in PHOTO mode also show it when RAW is active.
                val isPro = uiState.cameraMode == CameraMode.PRO
                if (!isPortraitOrNight && (isPro || uiState.rawCaptureMode != RawCaptureMode.OFF)) {
                    val rawLabel = when (uiState.rawCaptureMode) {
                        RawCaptureMode.OFF -> "JPEG"
                        RawCaptureMode.DNG_ONLY -> "RAW"
                        RawCaptureMode.JPEG_AND_DNG -> if (isPro) "JPEG+RAW" else "RAW+"
                    }
                    val rawColor = when (uiState.rawCaptureMode) {
                        RawCaptureMode.OFF -> StuDOWhite.copy(alpha = 0.90f)
                        RawCaptureMode.DNG_ONLY -> ChampagneGold
                        RawCaptureMode.JPEG_AND_DNG -> ChampagneGold
                    }
                    val isRawActive = uiState.rawCaptureMode != RawCaptureMode.OFF

                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(8.dp),
                                cornerRadius = 8.dp,
                                isActive = isRawActive,
                                isEnabled = !uiState.isRecordingVideo && !uiState.isCapturing,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.20f
                            )
                            .liquidTactileClickable(
                                enabled = !uiState.isRecordingVideo && !uiState.isCapturing,
                                onLongClick = {
                                    if (canImportFromBrand) {
                                        isBrandPressed = false
                                        onTriggerHaptic()
                                        showSourceSelector = true
                                    }
                                }
                            ) {
                                onCycleRawMode()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("raw_format_toggle_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = rawLabel,
                            color = rawColor,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // HDR badge & capture priority: strictly exclusive to PHOTO mode; HDR reveals with spring glow only when active
                if (isPhotoMode) {
                    AnimatedVisibility(
                        visible = uiState.isHdrEnabled,
                        enter = expandHorizontally(
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                            expandFrom = Alignment.Start
                        ) + fadeIn(animationSpec = tween(180)),
                        exit = shrinkHorizontally(
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 460f),
                            shrinkTowards = Alignment.Start
                        ) + fadeOut(animationSpec = tween(140))
                    ) {
                        val hdrCd = stringResource(R.string.hdr_toggle_cd_on)
                        Box(
                            modifier = Modifier
                                .liquidGlassChipSurface(
                                    shape = RoundedCornerShape(8.dp),
                                    cornerRadius = 8.dp,
                                    isActive = true,
                                    isEnabled = !uiState.isRecordingVideo && !uiState.isCapturing,
                                    accentColor = ChampagneGold,
                                    activeFillAlpha = 0.22f
                                )
                                .liquidTactileClickable(
                                    enabled = !uiState.isRecordingVideo && !uiState.isCapturing,
                                    role = androidx.compose.ui.semantics.Role.Switch,
                                    onLongClick = {
                                        if (canImportFromBrand) {
                                            isBrandPressed = false
                                            onTriggerHaptic()
                                            showSourceSelector = true
                                        }
                                    }
                                ) {
                                    onToggleHdr()
                                }
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                .semantics { contentDescription = hdrCd }
                                .testTag("top_hdr_badge")
                        ) {
                            Text(
                                text = "HDR",
                                color = ChampagneGold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // STANDARD / HI-RES Capture Priority badge: strictly exclusive to PHOTO mode
                    val isHiResPriority = uiState.capturePriority == CapturePriority.QUALITY
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(8.dp),
                                cornerRadius = 8.dp,
                                isActive = true,
                                accentColor = if (isHiResPriority) ChampagneGold else StuDOGreen,
                                activeFillAlpha = 0.18f
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                            .testTag("top_capture_priority_badge")
                    ) {
                        Text(
                            text = if (isHiResPriority) "HI-RES" else "STANDARD",
                            color = if (isHiResPriority) ChampagneGold else Color(0xFFA5D6A7),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                } // end Photo/Pro badges
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Right Glass Capsule: Existing Mode-Specific Camera Controls (order & visibility preserved)
        Row(
            modifier = Modifier
                .onGloballyPositioned { coords ->
                    onRightCapsuleBoundsChanged?.invoke(coords.boundsInRoot())
                }
                .liquidGlassSurface(
                    shape = RoundedCornerShape(22.dp),
                    cornerRadius = 22.dp,
                    topColor = LiquidGlassSurfaceFill,
                    bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.28f,
                    warmHighlightAlpha = 0.05f,
                    specularSheenAlpha = 0.12f
                )
                .padding(horizontal = 7.dp, vertical = 5.dp)
                .testTag("top_right_controls_capsule"),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (uiState.cameraMode == CameraMode.SLOW_MOTION) {
                // High-speed framerate selector pill (240 / 120 FPS, or 60 FPS fallback)
                val fpsOptions = uiState.supportedSlowMotionFps.ifEmpty { listOf(60) }
                Row(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .testTag("slow_mo_fps_pill"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    fpsOptions.forEach { fps ->
                        val isSelected = uiState.selectedSlowMotionFps == fps
                        val chipLabel = if (fps == 60 && uiState.isSlowMotionFallback60) {
                            "60 FPS"
                        } else {
                            "${fps}FPS"
                        }
                        Box(
                            modifier = Modifier
                                .liquidGlassChipSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    cornerRadius = 14.dp,
                                    isActive = isSelected,
                                    isEnabled = !uiState.isRecordingVideo,
                                    accentColor = ChampagneGold,
                                    activeFillAlpha = 0.22f
                                )
                                .liquidTactileClickable(
                                    enabled = !uiState.isRecordingVideo && fpsOptions.size > 1,
                                    onClick = {
                                        if (onSelectSlowMotionFps != null) {
                                            onSelectSlowMotionFps(fps)
                                        } else {
                                            onCycleSlowMotionFps?.invoke()
                                        }
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("slow_mo_fps_${fps}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chipLabel,
                                color = if (isSelected) ChampagneGold else StuDOWhite.copy(alpha = 0.86f),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Microphone audio toggle button
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = !uiState.isAudioEnabled,
                            accentColor = StuDORed
                        )
                        .liquidTactileClickable(
                            onClick = { onToggleAudio?.invoke() }
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("slow_mo_mic_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isAudioEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = if (uiState.isAudioEnabled) "Microphone Enabled" else "Microphone Muted",
                        tint = if (uiState.isAudioEnabled) StuDOWhite.copy(alpha = 0.94f) else StuDORed,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Torch Flash button
                val torchActive = uiState.flashMode == FlashMode.TORCH
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = torchActive,
                            isEnabled = uiState.isFlashAvailable,
                            accentColor = ChampagneGold
                        )
                        .liquidTactileClickable(
                            enabled = uiState.isFlashAvailable,
                            onClick = onCycleFlash
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("slow_mo_torch_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Highlight,
                        contentDescription = "Torch: ${if (torchActive) "On" else "Off"}",
                        tint = if (torchActive) ChampagneGold else if (uiState.isFlashAvailable) StuDOSilver else StuDOSilverMuted.copy(alpha = 0.40f),
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Settings button
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onOpenSettings
                        )
                        .testTag("top_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Camera Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else if (uiState.cameraMode == CameraMode.VIDEO) {
                // Video Quality & FPS Pill (e.g. "1080P · AUTO") - opens anchored Video Settings Panel
                val qualityLabel = when (uiState.videoQuality) {
                    VideoQualityOption.QUALITY_2160P -> "4K"
                    VideoQualityOption.QUALITY_1080P -> "1080P"
                    VideoQualityOption.QUALITY_720P -> "720P"
                    VideoQualityOption.QUALITY_480P -> "480P"
                }
                val resFpsLabel = "$qualityLabel · ${uiState.videoFps.shortLabel}"
                val isVideoPanelOpen = uiState.isVideoSettingsPanelOpen

                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = isVideoPanelOpen,
                            isEnabled = !uiState.isRecordingVideo,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = {
                                if (onToggleVideoSettingsPanel != null) {
                                    onToggleVideoSettingsPanel()
                                } else {
                                    onCycleVideoQualityAndFps?.invoke()
                                }
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("video_quality_fps_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = resFpsLabel,
                        color = if (isVideoPanelOpen) ChampagneGold else StuDOWhite.copy(alpha = 0.94f),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Video Aspect Ratio selector pill (shown when device supports >1 video aspect ratio)
                if (uiState.isVideoRecordingSupported && uiState.supportedVideoAspectRatios.size > 1) {
                    Box(
                        modifier = Modifier
                            .alpha(nonEssentialAlpha)
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                isActive = false,
                                isEnabled = !uiState.isRecordingVideo
                            )
                            .liquidTactileClickable(
                                enabled = !uiState.isRecordingVideo,
                                onClick = { onCycleVideoAspectRatio?.invoke() }
                            )
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                            .testTag("video_aspect_ratio_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = uiState.videoAspectRatio.displayName,
                            color = if (!uiState.isRecordingVideo) StuDOWhite.copy(alpha = 0.94f) else StuDOSilverMuted.copy(alpha = 0.40f),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Video Stabilization (EIS) toggle pill (strictly shown when hardware supports EIS)
                if (uiState.isVideoStabilizationSupported) {
                    val isEisEnabled = uiState.isVideoStabilizationEnabled
                    Box(
                        modifier = Modifier
                            .alpha(nonEssentialAlpha)
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                isActive = isEisEnabled,
                                isEnabled = !uiState.isRecordingVideo,
                                accentColor = ChampagneGold
                            )
                            .liquidTactileClickable(
                                enabled = !uiState.isRecordingVideo,
                                onClick = { onToggleVideoStabilization?.invoke() }
                            )
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                            .testTag("video_stabilization_toggle_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "EIS",
                            color = if (isEisEnabled) ChampagneGold else StuDOSilverMuted,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Microphone audio toggle button (essential during recording)
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = !uiState.isAudioEnabled,
                            accentColor = StuDORed
                        )
                        .liquidTactileClickable(
                            onClick = { onToggleAudio?.invoke() }
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("video_mic_top_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isAudioEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = if (uiState.isAudioEnabled) "Microphone Enabled" else "Microphone Muted",
                        tint = if (uiState.isAudioEnabled) StuDOWhite.copy(alpha = 0.94f) else StuDORed,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Torch Flash button
                val torchActive = uiState.flashMode == FlashMode.TORCH
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = torchActive,
                            isEnabled = uiState.isFlashAvailable,
                            accentColor = ChampagneGold
                        )
                        .liquidTactileClickable(
                            enabled = uiState.isFlashAvailable,
                            onClick = onCycleFlash
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("video_torch_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Highlight,
                        contentDescription = "Torch: ${if (torchActive) "On" else "Off"}",
                        tint = if (torchActive) ChampagneGold else if (uiState.isFlashAvailable) StuDOSilver else StuDOSilverMuted.copy(alpha = 0.40f),
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Settings button (fades to 30% during recording; compact Box avoids M3 48dp hitbox overlap)
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onOpenSettings
                        )
                        .testTag("top_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Camera Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else if (uiState.cameraMode == CameraMode.DUAL_VIDEO || uiState.cameraMode == CameraMode.SPOT_COLOR_VIDEO) {
                // Microphone audio toggle button for Dual Video & Spot Color Video
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = !uiState.isAudioEnabled,
                            accentColor = StuDORed
                        )
                        .liquidTactileClickable(
                            onClick = { onToggleAudio?.invoke() }
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("video_mic_top_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isAudioEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = if (uiState.isAudioEnabled) "Microphone Enabled" else "Microphone Muted",
                        tint = if (uiState.isAudioEnabled) StuDOWhite.copy(alpha = 0.94f) else StuDORed,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Torch Flash button in Spot Color Video
                if (uiState.cameraMode == CameraMode.SPOT_COLOR_VIDEO) {
                    val torchActive = uiState.flashMode == FlashMode.TORCH
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                isActive = torchActive,
                                isEnabled = uiState.isFlashAvailable,
                                accentColor = ChampagneGold
                            )
                            .liquidTactileClickable(
                                enabled = uiState.isFlashAvailable,
                                onClick = onCycleFlash
                            )
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                            .testTag("video_torch_toggle_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Highlight,
                            contentDescription = "Torch: ${if (torchActive) "On" else "Off"}",
                            tint = if (torchActive) ChampagneGold else if (uiState.isFlashAvailable) StuDOSilver else StuDOSilverMuted.copy(alpha = 0.40f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // Aspect Ratio selector pill
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onCycleAspectRatio
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("aspect_ratio_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.aspectRatio.displayName,
                        color = if (!uiState.isRecordingVideo) StuDOWhite.copy(alpha = 0.94f) else StuDOSilverMuted.copy(alpha = 0.40f),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Settings button
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onOpenSettings
                        )
                        .testTag("top_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Camera Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else if (uiState.cameraMode == CameraMode.DUAL_PHOTO || uiState.cameraMode == CameraMode.SPOT_COLOR_PHOTO) {
                // Quick Settings / Pro Tools Drawer Button (Timer, Grid, Level, Sound)
                val isToolsActive = uiState.selectedTimer != CaptureTimer.OFF ||
                    uiState.selectedGrid != GridOption.OFF ||
                    uiState.isLevelIndicatorEnabled ||
                    uiState.isHistogramEnabled ||
                    uiState.isQuickSettingsOpen

                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = isToolsActive,
                            isEnabled = !uiState.isCapturing,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isCapturing,
                            onClick = onToggleQuickSettings
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("top_tools_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        StuDOGlyphIcon(
                            glyph = StuDOSettingGlyph.ADVANCED_TUNING,
                            contentDescription = "Camera Pro Tools",
                            tint = if (isToolsActive) ChampagneGold else StuDOSilver,
                            size = 13.dp
                        )
                        if (uiState.selectedTimer != CaptureTimer.OFF) {
                            Text(
                                text = uiState.activeTimerLabel,
                                color = ChampagneGold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Aspect Ratio Selector
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = false,
                            isEnabled = !uiState.isCapturing
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isCapturing,
                            onClick = onCycleAspectRatio
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("aspect_ratio_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.aspectRatio.displayName,
                        color = if (!uiState.isCapturing) StuDOWhite.copy(alpha = 0.94f) else StuDOSilverMuted.copy(alpha = 0.40f),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Flash toggle for Spot Color Photo
                if (uiState.cameraMode == CameraMode.SPOT_COLOR_PHOTO) {
                    val flashActive = uiState.flashMode != FlashMode.OFF
                    val canToggleFlash = uiState.isFlashAvailable && !uiState.isCapturing
                    val flashIcon = when (uiState.flashMode) {
                        FlashMode.AUTO -> Icons.Default.FlashAuto
                        FlashMode.ON -> Icons.Default.FlashOn
                        FlashMode.OFF -> Icons.Default.FlashOff
                        FlashMode.TORCH -> Icons.Default.Highlight
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                isActive = flashActive,
                                isEnabled = canToggleFlash,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.18f
                            )
                            .liquidTactileClickable(
                                enabled = canToggleFlash,
                                onClick = onCycleFlash
                            )
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                            .testTag("flash_toggle_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = flashIcon,
                            contentDescription = stringResource(R.string.flash_cd_mode, uiState.flashMode.displayName),
                            tint = if (flashActive) ChampagneGold else if (uiState.isFlashAvailable) StuDOSilver else StuDOSilverMuted.copy(alpha = 0.40f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // Settings button
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp,
                            isActive = false,
                            isEnabled = !uiState.isCapturing
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isCapturing,
                            onClick = onOpenSettings
                        )
                        .testTag("top_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Camera Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else {
                // Live Filter Selector Pill
                val isFilterActive = uiState.selectedFilter != CameraFilter.NATURAL
                val filterChipActive = isFilterActive || uiState.isFilterSelectorOpen
                val filterAccent = if (isFilterActive) uiState.selectedFilter.tintColor else ChampagneGold
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = filterChipActive,
                            isEnabled = !uiState.isRecordingVideo,
                            accentColor = filterAccent,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onToggleFilterSelector
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("top_filter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Tone Filters",
                            tint = if (isFilterActive) uiState.selectedFilter.tintColor else StuDOSilver,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = uiState.selectedFilter.displayName.uppercase(),
                            color = if (isFilterActive) uiState.selectedFilter.tintColor else StuDOSilver,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Quick Settings / Pro Tools Drawer Button
                val isToolsActive = uiState.selectedTimer != CaptureTimer.OFF ||
                    uiState.selectedGrid != GridOption.OFF ||
                    uiState.isLevelIndicatorEnabled ||
                    uiState.isHistogramEnabled ||
                    uiState.isQuickSettingsOpen

                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = isToolsActive,
                            isEnabled = !uiState.isRecordingVideo,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onToggleQuickSettings
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("top_tools_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        StuDOGlyphIcon(
                            glyph = StuDOSettingGlyph.ADVANCED_TUNING,
                            contentDescription = "Camera Pro Tools",
                            tint = if (isToolsActive) ChampagneGold else StuDOSilver,
                            size = 13.dp
                        )
                        if (uiState.selectedTimer != CaptureTimer.OFF) {
                            Text(
                                text = uiState.activeTimerLabel,
                                color = ChampagneGold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Aspect Ratio Selector
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onCycleAspectRatio
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("aspect_ratio_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiState.aspectRatio.displayName,
                        color = if (!uiState.isRecordingVideo) StuDOWhite.copy(alpha = 0.94f) else StuDOSilverMuted.copy(alpha = 0.40f),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Flash / Front Screen Flash button in liquid glass chip
                val isScreenFlashMode = !uiState.isFlashAvailable && uiState.isScreenFlashAvailable
                val canToggleFlash = (uiState.isFlashAvailable || uiState.isScreenFlashAvailable) && !uiState.isRecordingVideo
                val flashActive = when {
                    uiState.isFlashAvailable -> uiState.flashMode != FlashMode.OFF
                    uiState.isScreenFlashAvailable -> uiState.screenFlashMode != ScreenFlashMode.OFF
                    else -> false
                }
                val flashAccentColor = if (isScreenFlashMode) Color(0xFFFFE5B4) else ChampagneGold
                val flashIconColor by animateColorAsState(
                    targetValue = when {
                        !canToggleFlash && !(uiState.isFlashAvailable || uiState.isScreenFlashAvailable) -> StuDOSilverMuted.copy(alpha = 0.40f)
                        isScreenFlashMode && flashActive -> Color(0xFFFFF3D6)
                        flashActive -> ChampagneGold
                        uiState.isFlashAvailable || uiState.isScreenFlashAvailable -> StuDOSilver
                        else -> StuDOSilverMuted.copy(alpha = 0.40f)
                    },
                    label = "flash_icon"
                )
                val flashContentDescription = if (isScreenFlashMode) {
                    when (uiState.screenFlashMode) {
                        ScreenFlashMode.OFF -> stringResource(R.string.screen_flash_cd_off)
                        ScreenFlashMode.AUTO -> stringResource(R.string.screen_flash_cd_auto)
                        ScreenFlashMode.ON -> stringResource(R.string.screen_flash_cd_on)
                    }
                } else {
                    stringResource(R.string.flash_cd_mode, uiState.flashMode.displayName)
                }

                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(14.dp),
                            cornerRadius = 14.dp,
                            isActive = flashActive,
                            isEnabled = canToggleFlash,
                            accentColor = flashAccentColor,
                            activeFillAlpha = if (isScreenFlashMode) 0.24f else 0.18f
                        )
                        .liquidTactileClickable(
                            enabled = canToggleFlash,
                            onClick = onCycleFlash
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("flash_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    val icon = if (isScreenFlashMode) {
                        when (uiState.screenFlashMode) {
                            ScreenFlashMode.AUTO -> Icons.Default.FlashAuto
                            ScreenFlashMode.ON -> Icons.Default.FlashOn
                            ScreenFlashMode.OFF -> Icons.Default.FlashOff
                        }
                    } else {
                        when (uiState.flashMode) {
                            FlashMode.AUTO -> Icons.Default.FlashAuto
                            FlashMode.ON -> Icons.Default.FlashOn
                            FlashMode.OFF -> Icons.Default.FlashOff
                            FlashMode.TORCH -> Icons.Default.Highlight
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = flashContentDescription,
                            tint = flashIconColor,
                            modifier = Modifier.size(14.dp)
                        )
                        if (isScreenFlashMode && flashActive) {
                            Text(
                                text = stringResource(R.string.screen_flash_badge),
                                color = flashIconColor,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("screen_flash_mode_badge")
                            )
                        }
                    }
                }

                // Settings button (compact Box avoids M3 48dp forced hitbox overlap with flash toggle)
                Box(
                    modifier = Modifier
                        .alpha(nonEssentialAlpha)
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp,
                            isActive = false,
                            isEnabled = !uiState.isRecordingVideo
                        )
                        .liquidTactileClickable(
                            enabled = !uiState.isRecordingVideo,
                            onClick = onOpenSettings
                        )
                        .testTag("top_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Camera Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveRecordingBadge(
    isPaused: Boolean,
    durationSeconds: Long
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recording_pulse")
    val recordingAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )

    val dotColor = if (isPaused) ChampagneGold else StuDORed.copy(alpha = recordingAlpha)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.testTag("video_recording_timer_badge")
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        val mins = durationSeconds / 60
        val secs = durationSeconds % 60
        val timeString = String.format(Locale.US, "%02d:%02d", mins, secs)
        Text(
            text = if (isPaused) "PAUSED $timeString" else timeString,
            color = if (isPaused) ChampagneGold else StuDOWhite,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun CameraSourceSelectorDialog(
    onOpenGallery: () -> Unit,
    onOpenFiles: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .liquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    cornerRadius = 24.dp,
                    topColor = GlassObsidianTop.copy(alpha = 0.90f),
                    bottomColor = GlassObsidianBottom.copy(alpha = 0.95f),
                    borderWidth = 1.dp,
                    coolHighlightAlpha = 0.28f,
                    warmHighlightAlpha = 0.06f,
                    specularSheenAlpha = 0.14f,
                    internalShadowAlpha = 0.28f
                )
                .padding(18.dp)
                .testTag("camera_source_selector_dialog")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "IMPORT PHOTO",
                            color = ChampagneGold,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.5.sp
                        )
                        Text(
                            text = "Open in Photo Editor",
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("source_selector_close_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .liquidGlassChipSurface(
                                    shape = CircleShape,
                                    cornerRadius = 17.dp,
                                    isActive = false
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close import source selector",
                                tint = StuDOSilver,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Option 1: Gallery (Android Photo Picker)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(18.dp),
                            cornerRadius = 18.dp,
                            isActive = true,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.16f
                        )
                        .liquidTactileClickable {
                            onDismiss()
                            onOpenGallery()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("source_selector_gallery_option"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(ChampagneGold.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = "Gallery",
                            tint = ChampagneGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Gallery",
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Choose from Albums & Media Library",
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.5.sp
                        )
                    }
                }

                // Option 2: Files (Storage Access Framework)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(18.dp),
                            cornerRadius = 18.dp,
                            isActive = true,
                            accentColor = ChampagneGold,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable {
                            onDismiss()
                            onOpenFiles()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("source_selector_files_option"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(ChampagneGold.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "Files",
                            tint = ChampagneGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Files",
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Browse device storage, downloads & folders",
                            color = StuDOSilverMuted,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.5.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("source_selector_cancel_button")
                    ) {
                        Text(
                            "Cancel",
                            color = StuDOSilver,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tactile Leica-inspired optical spec engraving positioned cleanly above the viewfinder.
 * Dynamically reflects real effective capture megapixels (e.g. 12.5MP, 9.4MP, 7.5MP) as
 * aspect ratio, resolution tier, or active lens changes.
 */
@Composable
fun ViewfinderOpticalSpecEngraving(
    uiState: CameraUiState,
    modifier: Modifier = Modifier
) {
    val mpText = uiState.formattedEffectiveMegapixels
    val focalPrefix = uiState.activeFocalLengthText?.takeIf { it.isNotBlank() }
    val priorityLabel = if (uiState.cameraMode == CameraMode.PHOTO) {
        when {
            uiState.photoResolution == PhotoResolution.ULTRA_RES && uiState.isUhrSupportedOnCurrentLens -> "UHR"
            uiState.capturePriority == CapturePriority.QUALITY -> "HI-RES"
            uiState.isHdrEnabled -> "HDR"
            else -> null
        }
    } else {
        null
    }
    Row(
        modifier = modifier
            .liquidGlassChipSurface(
                shape = RoundedCornerShape(50),
                cornerRadius = 16.dp,
                isActive = false,
                activeFillAlpha = 0.14f
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Optical output spec ${uiState.aspectRatio.displayName} $mpText"
            }
            .testTag("viewfinder_optical_spec_engraving"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (focalPrefix != null) {
            Text(
                text = focalPrefix,
                color = StuDOSilverMuted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp
            )
            Text(
                text = "·",
                color = StuDOSilverMuted.copy(alpha = 0.6f),
                fontSize = 9.5.sp
            )
        }
        Text(
            text = uiState.aspectRatio.displayName,
            color = StuDOSilver,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp
        )
        Text(
            text = "·",
            color = StuDOSilverMuted.copy(alpha = 0.6f),
            fontSize = 9.5.sp
        )
        Text(
            text = mpText,
            color = ChampagneGold.copy(alpha = 0.94f),
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier.testTag("viewfinder_resolution_engraving")
        )
        if (priorityLabel != null) {
            Text(
                text = "·",
                color = StuDOSilverMuted.copy(alpha = 0.6f),
                fontSize = 9.5.sp
            )
            Text(
                text = priorityLabel,
                color = StuDOWhite.copy(alpha = 0.80f),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp
            )
        }
    }
}


