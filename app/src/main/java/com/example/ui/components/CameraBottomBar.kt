package com.example.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.MediaItem
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.StuDOAmber
import com.example.ui.theme.StuDOBlack
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraBottomBar(
    uiState: CameraUiState,
    onCaptureClick: () -> Unit,
    onModeSelect: (CameraMode) -> Unit,
    onToggleLens: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onThumbnailClick: (Uri) -> Unit,
    onTogglePauseResume: (() -> Unit)? = null,
    onToggleAudio: (() -> Unit)? = null,
    onSelectLensPreset: ((com.example.model.CameraLensOption) -> Unit)? = null,
    onShutterPress: (() -> Unit)? = null,
    onShutterRelease: (() -> Unit)? = null,
    onToggleMoreDrawer: () -> Unit = {},
    onExitMoreMode: () -> Unit = {},
    instantThumbnailBitmap: Bitmap? = null,
    modifier: Modifier = Modifier
) {
    val haptic = rememberStuDOHaptic(uiState.isHapticFeedbackEnabled)
    val coroutineScope = rememberCoroutineScope()
    var isPressed by remember { mutableStateOf(false) }

    // Press Down: smoothly compress inner shutter circle (0.88f, stiffness=600f); Release/Fire: bounce back (dampingRatio=0.65f)
    val innerShutterScale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1.0f,
        animationSpec = if (isPressed) {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 600f)
        } else {
            spring(dampingRatio = 0.65f, stiffness = 480f)
        },
        label = "shutter_inner_press_scale"
    )
    // Press Down: illuminate outer metallic bezel ring with subtle Champagne Gold (#E2B144) rim glow
    val pressRimGlowAlpha by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 90 else 150, easing = FastOutSlowInEasing),
        label = "shutter_press_rim_glow"
    )
    val shutterRingPulse = remember { Animatable(0f) }
    val shutterSweepProgress = remember { Animatable(0f) }
    val thumbPopScale = remember { Animatable(1f) }
    val thumbRimFlashAlpha = remember { Animatable(0f) }
    val latestIsVideoBasedMode by androidx.compose.runtime.rememberUpdatedState(uiState.isVideoSessionMode)
    LaunchedEffect(uiState.shutterFlashTrigger) {
        if (uiState.shutterFlashTrigger > 0L) {
            shutterRingPulse.snapTo(0f)
            shutterSweepProgress.snapTo(0f)
            launch {
                val pulseMs = if (latestIsVideoBasedMode) 360 else 140
                shutterRingPulse.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = pulseMs, easing = FastOutSlowInEasing)
                )
            }
            launch {
                shutterSweepProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    LaunchedEffect(uiState.thumbnailSaveConfirmTrigger) {
        if (uiState.thumbnailSaveConfirmTrigger > 0L) {
            thumbPopScale.snapTo(0.84f)
            thumbRimFlashAlpha.snapTo(1f)
            launch {
                thumbPopScale.animateTo(
                    targetValue = 1.05f,
                    animationSpec = tween(durationMillis = 85, easing = FastOutSlowInEasing)
                )
                thumbPopScale.animateTo(
                    targetValue = 1.0f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 560f)
                )
            }
            launch {
                thumbRimFlashAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            AnimatedVisibility(
                visible = uiState.isNightCapturing,
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(180)) + shrinkVertically()
            ) {
                NightHoldSteadyPill(
                    statusText = uiState.nightCaptureStatusText,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Dynamic Liquid Glass Zoom Pill -> Curved Glass Zoom Arc on touch-and-hold / drag.
            // Collapses into a single compact curved-zoom-only pill when secondary panels/HUDs are open,
            // and auto-collapses after inactivity in Photo / Video modes.
            val isDenseSecondaryPanelOpen = uiState.cameraMode == CameraMode.PORTRAIT ||
                uiState.cameraMode == CameraMode.PRO ||
                uiState.isDualCaptureMode ||
                uiState.isSpotColorMode
            val isBackCameraActive = uiState.lensFacing == androidx.camera.core.CameraSelector.LENS_FACING_BACK
            if (!uiState.isDualCaptureMode || uiState.isDualCameraSupported) {
                CurvedZoomControl(
                    zoomRatio = uiState.zoomRatio,
                    minZoomRatio = uiState.minZoomRatio,
                    maxZoomRatio = uiState.maxZoomRatio,
                    hapticsEnabled = uiState.isHapticFeedbackEnabled,
                    onZoomChange = onZoomChange,
                    forceCompactPill = isDenseSecondaryPanelOpen,
                    modeKey = uiState.cameraMode,
                    lenses = if (isBackCameraActive && !uiState.isDualCaptureMode) uiState.availableRearLenses else emptyList(),
                    activeLensId = if (isBackCameraActive) uiState.activeLensId else null,
                    activeLensType = if (isBackCameraActive) uiState.activeLensType else com.example.model.HardwareLensType.MAIN,
                    onLensSelected = onSelectLensPreset
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val isCaptureBusy = uiState.isRecordingVideo ||
                uiState.isTimelapseRecording ||
                uiState.isTimelapseEncoding ||
                uiState.isPanoramaCapturing ||
                uiState.isPanoramaStitching ||
                uiState.isDualCaptureEncoding ||
                uiState.isSpotColorEncoding

            // PHOTO / PORTRAIT / NIGHT / PRO / VIDEO / MORE Mode Selector with Elastic Glass Droplet Physics
            AnimatedVisibility(
                visible = !isCaptureBusy,
                enter = fadeIn(tween(200)) + expandVertically(),
                exit = fadeOut(tween(180)) + shrinkVertically()
            ) {
                ElasticModeSelector(
                    selectedMode = uiState.cameraMode,
                    isMoreDrawerExpanded = uiState.isMoreDrawerExpanded,
                    enabled = !isCaptureBusy && !uiState.isCapturing && !uiState.isNightCapturing,
                    onModeSelected = { targetMode ->
                        if (uiState.cameraMode != targetMode) {
                            haptic.tick()
                            onModeSelect(targetMode)
                        }
                    },
                    onToggleMoreDrawer = {
                        haptic.tick()
                        onToggleMoreDrawer()
                    },
                    onExitMoreMode = {
                        haptic.tick()
                        onExitMoreMode()
                    },
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }

            val isVideoBasedMode = uiState.isVideoSessionMode
            val isAnyVideo = uiState.isAnyVideoCaptureMode
            if (isVideoBasedMode && uiState.isCameraReady && !uiState.isVideoRecordingSupported) {
                Text(
                    text = "Video recording unavailable on this sensor",
                    color = StuDOSilverMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            // Main Controls: [Gallery / Pause] ---- [Liquid Glass Shutter] ---- [Lens Switch / Mic]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isRecording = uiState.isRecordingVideo
                val isVideoMode = isAnyVideo

                if (isRecording) {
                    // Left control during recording: Pause / Resume Button
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(20.dp),
                                cornerRadius = 20.dp,
                                topColor = LiquidGlassSurfaceFill,
                                bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                                borderWidth = 1.dp,
                                coolHighlightAlpha = if (uiState.isRecordingPaused) 0.48f else 0.28f,
                                warmHighlightAlpha = 0.05f,
                                specularSheenAlpha = 0.14f,
                                activeGlowColor = if (uiState.isRecordingPaused) ChampagneGold else null
                            )
                            .liquidTactileClickable {
                                onTogglePauseResume?.invoke()
                            }
                            .testTag("video_pause_resume_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (uiState.isRecordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (uiState.isRecordingPaused) "Resume Video" else "Pause Video",
                            tint = if (uiState.isRecordingPaused) ChampagneGold else StuDOWhite.copy(alpha = 0.96f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                } else {
                    // Left: Recent capture thumbnail in Liquid Glass container (synced with MediaStore)
                    val displayItem = uiState.latestMediaItem
                        ?: uiState.galleryItems.firstOrNull {
                            it.uri == uiState.lastCapturedUri ||
                                (uiState.lastCapturedUri != null && it.uri.lastPathSegment != null && it.uri.lastPathSegment == uiState.lastCapturedUri.lastPathSegment)
                        }
                        ?: uiState.galleryItems.firstOrNull()
                        ?: uiState.lastCapturedUri?.let { uri ->
                            val isLikelyVideo = isVideoMode ||
                                uiState.cameraMode == CameraMode.TIMELAPSE ||
                                uri.toString().contains("video")
                            MediaItem(
                                id = uri.lastPathSegment?.toLongOrNull() ?: System.currentTimeMillis(),
                                uri = uri,
                                isVideo = isLikelyVideo,
                                displayName = if (isLikelyVideo) "Video" else "Photo",
                                dateAdded = System.currentTimeMillis() / 1000,
                                mimeType = if (isLikelyVideo) "video/mp4" else "image/jpeg",
                                sizeBytes = 0L,
                                width = 0,
                                height = 0,
                                durationMs = 0L
                            )
                        }
                    val targetThumbUri = displayItem?.uri
                    val galleryClickable = (targetThumbUri != null || uiState.galleryItems.isNotEmpty()) &&
                        !uiState.isRecordingVideo &&
                        !uiState.isNightCapturing
                    val thumbBorderFlash = thumbRimFlashAlpha.value
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                val s = thumbPopScale.value
                                scaleX = s
                                scaleY = s
                            }
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(20.dp),
                                cornerRadius = 20.dp,
                                topColor = LiquidGlassSurfaceFill,
                                bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                                borderWidth = if (thumbBorderFlash > 0.02f) 2.dp else 1.dp,
                                coolHighlightAlpha = (0.28f + thumbBorderFlash * 0.70f).coerceAtMost(1f),
                                warmHighlightAlpha = (0.05f + thumbBorderFlash * 0.50f).coerceAtMost(0.8f),
                                specularSheenAlpha = (0.14f + thumbBorderFlash * 0.45f).coerceAtMost(0.75f),
                                activeGlowColor = if (thumbBorderFlash > 0.02f) {
                                    Color.White.copy(alpha = thumbBorderFlash)
                                } else {
                                    null
                                }
                            )
                            .then(
                                if (thumbBorderFlash > 0.02f) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = Color.White.copy(alpha = thumbBorderFlash * 0.96f),
                                        shape = RoundedCornerShape(20.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .liquidTactileClickable(enabled = galleryClickable) {
                                val resolvedUri = targetThumbUri ?: uiState.galleryItems.firstOrNull()?.uri
                                resolvedUri?.let { uri -> onThumbnailClick(uri) }
                            }
                            .testTag("gallery_thumbnail_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        val activeInstantPreview = instantThumbnailBitmap?.takeUnless { it.isRecycled }
                        if (activeInstantPreview != null) {
                            Image(
                                bitmap = activeInstantPreview.asImageBitmap(),
                                contentDescription = "Latest captured photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .border(
                                        width = 0.9.dp,
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = 0.28f),
                                                Color.White.copy(alpha = 0.06f)
                                            )
                                        ),
                                        shape = RoundedCornerShape(15.dp)
                                    )
                                    .testTag("gallery_instant_thumbnail_preview")
                            )
                        } else {
                            AnimatedContent(
                                targetState = displayItem,
                                contentKey = { item -> item?.uri?.toString() ?: "empty_media" },
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(durationMillis = 260)) togetherWith
                                        fadeOut(animationSpec = tween(durationMillis = 220))
                                },
                                label = "recent_thumbnail_crossfade"
                            ) { animatedItem ->
                                if (animatedItem != null) {
                                    MediaThumbnailView(
                                        item = animatedItem,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(15.dp))
                                            .border(
                                                width = 0.9.dp,
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.28f),
                                                        Color.White.copy(alpha = 0.06f)
                                                    )
                                                ),
                                                shape = RoundedCornerShape(15.dp)
                                            ),
                                        mediaRevision = uiState.galleryMediaRevision
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(15.dp))
                                            .testTag("gallery_thumbnail_empty_icon"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhotoLibrary,
                                            contentDescription = "No photos or videos",
                                            tint = StuDOSilver.copy(alpha = 0.68f),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.isSavingMedia && activeInstantPreview == null) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = StuDOWhite,
                                    strokeWidth = 2.dp
                                )
                            }
                        }
                    }
                }

                val isVideoRecordingUnavailable = isVideoBasedMode && !uiState.isVideoRecordingSupported
                val isNightMode = uiState.cameraMode == CameraMode.NIGHT
                val isNightCapturing = uiState.isNightCapturing
                val isHdrCapturing = uiState.isHdrCapturing
                val isProcessingBusy = uiState.isTimelapseEncoding ||
                    uiState.isPanoramaStitching ||
                    uiState.isDualCaptureEncoding ||
                    uiState.isSpotColorEncoding
                val isActiveCaptureStoppable = isRecording || uiState.isTimelapseRecording || uiState.isPanoramaCapturing
                val isCaptureLocked = uiState.isCapturing || isNightCapturing || isHdrCapturing || isProcessingBusy
                val showShutterSpinner = (uiState.isCapturing && uiState.isShutterSpinnerVisible && !isHdrCapturing) || isProcessingBusy
                val isShutterDisabled = (isVideoBasedMode && (!uiState.isVideoRecordingSupported || !uiState.isCameraReady)) ||
                    (uiState.isDualCaptureMode && (!uiState.isDualCameraSupported || uiState.isDualCaptureEncoding)) ||
                    (uiState.isSpotColorMode && (uiState.isSpotColorEncoding || !uiState.isCameraReady))

                val isSportsMode = uiState.cameraMode == CameraMode.SPORTS
                val isSportsBurstActive = isSportsMode && uiState.isSportsBurstActive
                val isStillCaptureClick = !isVideoBasedMode &&
                    uiState.cameraMode != CameraMode.PANORAMA &&
                    uiState.cameraMode != CameraMode.TIMELAPSE

                val latestIsCaptureLocked by androidx.compose.runtime.rememberUpdatedState(isCaptureLocked)
                val latestIsShutterDisabled by androidx.compose.runtime.rememberUpdatedState(isShutterDisabled)
                val latestIsStillCaptureClick by androidx.compose.runtime.rememberUpdatedState(isStillCaptureClick)
                val latestOnCaptureClick by androidx.compose.runtime.rememberUpdatedState(onCaptureClick)
                val latestOnShutterPress by androidx.compose.runtime.rememberUpdatedState(onShutterPress)
                val latestOnShutterRelease by androidx.compose.runtime.rememberUpdatedState(onShutterRelease)

                // Center: Physical Optical Liquid Glass Shutter / Video Stop Button
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .semantics {
                            contentDescription = when {
                                isVideoRecordingUnavailable -> "Video recording unavailable on this sensor"
                                isRecording -> "Stop Recording"
                                uiState.isDualCaptureEncoding -> "Saving Dual Video"
                                uiState.cameraMode == CameraMode.DUAL_VIDEO -> "Record Dual Video"
                                uiState.cameraMode == CameraMode.DUAL_PHOTO -> "Capture Dual Photo"
                                uiState.isSpotColorEncoding -> "Saving Spot Color Video"
                                uiState.cameraMode == CameraMode.SPOT_COLOR_VIDEO -> "Record Spot Color Video"
                                uiState.cameraMode == CameraMode.SPOT_COLOR_PHOTO -> "Capture Spot Color Photo"
                                uiState.isPanoramaStitching -> "Stitching Panorama"
                                uiState.isPanoramaCapturing -> "Stop Panorama"
                                uiState.cameraMode == CameraMode.PANORAMA -> "Start Panorama"
                                uiState.isTimelapseEncoding -> "Finalizing Timelapse"
                                uiState.isTimelapseRecording -> "Stop Timelapse"
                                uiState.cameraMode == CameraMode.TIMELAPSE -> "Start Timelapse"
                                isSportsMode -> "Capture Action Shot or Hold for Burst"
                                isVideoMode -> "Record Video"
                                isNightCapturing -> "Night capture in progress"
                                isNightMode -> "Capture Night Photo"
                                else -> "Take Photo"
                            }
                        }
                        .pointerInput(isSportsMode) {
                            if (isSportsMode) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    if (!latestIsCaptureLocked && !latestIsShutterDisabled) {
                                        isPressed = true
                                        haptic.tick()
                                        coroutineScope.launch {
                                            shutterRingPulse.snapTo(0f)
                                            shutterRingPulse.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                                            )
                                        }
                                        val pressCb = latestOnShutterPress
                                        if (pressCb != null) {
                                            pressCb()
                                        } else {
                                            latestOnCaptureClick()
                                        }
                                        try {
                                            waitForUpOrCancellation()
                                        } finally {
                                            isPressed = false
                                            latestOnShutterRelease?.invoke()
                                        }
                                    }
                                }
                            } else {
                                detectTapGestures(
                                    onPress = {
                                        if (!latestIsCaptureLocked && !latestIsShutterDisabled) {
                                            isPressed = true
                                            haptic.tick()
                                            try {
                                                tryAwaitRelease()
                                            } finally {
                                                isPressed = false
                                                latestOnShutterRelease?.invoke()
                                            }
                                        }
                                    },
                                    onTap = {
                                        if (!latestIsCaptureLocked && !latestIsShutterDisabled) {
                                            if (!latestIsStillCaptureClick) {
                                                haptic.confirm()
                                            }
                                            coroutineScope.launch {
                                                shutterRingPulse.snapTo(0f)
                                                shutterSweepProgress.snapTo(0f)
                                                val pulseMs = if (latestIsStillCaptureClick) 140 else 360
                                                launch {
                                                    shutterRingPulse.animateTo(
                                                        targetValue = 1f,
                                                        animationSpec = tween(durationMillis = pulseMs, easing = FastOutSlowInEasing)
                                                    )
                                                }
                                                if (latestIsStillCaptureClick) {
                                                    launch {
                                                        shutterSweepProgress.animateTo(
                                                            targetValue = 1f,
                                                            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                                                        )
                                                    }
                                                }
                                            }
                                            latestOnCaptureClick()
                                        }
                                    }
                                )
                            }
                        }
                        .testTag("camera_shutter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    val ringAccent by animateColorAsState(
                        targetValue = when {
                            isRecording || uiState.isTimelapseRecording -> StuDORed
                            uiState.isPanoramaCapturing || uiState.isPanoramaStitching || uiState.isTimelapseEncoding -> ChampagneGold
                            isNightCapturing || isNightMode || isHdrCapturing || isSportsBurstActive -> ChampagneGold
                            uiState.cameraMode == CameraMode.PORTRAIT ||
                                uiState.cameraMode == CameraMode.PRO ||
                                uiState.cameraMode.isMoreDrawerMode -> ChampagneGold
                            isVideoRecordingUnavailable -> StuDOSilverMuted.copy(alpha = 0.35f)
                            else -> Color.White
                        },
                        animationSpec = tween(220),
                        label = "shutter_ring_accent"
                    )
                    val animatedNightProgress by animateFloatAsState(
                        targetValue = if (isNightCapturing) uiState.nightCaptureProgress.coerceIn(0f, 1f) else 0f,
                        animationSpec = tween(durationMillis = 160),
                        label = "night_shutter_progress"
                    )
                    val animatedHdrProgress by animateFloatAsState(
                        targetValue = if (isHdrCapturing) uiState.hdrCaptureProgress.coerceIn(0f, 1f) else 0f,
                        animationSpec = tween(durationMillis = 160),
                        label = "hdr_shutter_progress"
                    )
                    val animatedSportsBurstProgress by animateFloatAsState(
                        targetValue = if (isSportsBurstActive) {
                            (uiState.sportsBurstCount.toFloat() / uiState.sportsBurstMaxFrames.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        },
                        animationSpec = tween(durationMillis = 90),
                        label = "sports_burst_shutter_progress"
                    )
                    val pulseProgress = shutterRingPulse.value
                    val sweepProgress = shutterSweepProgress.value
                    val pressGlow = pressRimGlowAlpha
                    val recordingBreath by rememberInfiniteTransition(label = "rec_shutter_breath").animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "rec_breath_progress"
                    )

                    Canvas(modifier = Modifier.size(86.dp)) {
                        val radius = size.minDimension / 2f
                        val ringStroke = 5.2.dp.toPx()
                        val ringRadius = radius - ringStroke / 2f

                        // Concentric expanding glass ring pulse on shutter capture
                        if (pulseProgress > 0.01f && pulseProgress < 0.99f) {
                            val pulseAlpha = (1f - pulseProgress) * 0.55f
                            val pulseColor = if (isVideoMode) StuDORed else ChampagneGold
                            drawCircle(
                                color = pulseColor.copy(alpha = pulseAlpha),
                                radius = radius + pulseProgress * 12.dp.toPx(),
                                style = Stroke(width = (1f - pulseProgress * 0.5f) * 2.4.dp.toPx())
                            )
                        } else if (isRecording || uiState.isTimelapseRecording) {
                            val breathAlpha = (1f - recordingBreath) * 0.42f
                            drawCircle(
                                color = StuDORed.copy(alpha = breathAlpha),
                                radius = radius + recordingBreath * 9.dp.toPx(),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }

                        // Soft dark ambient frosted glass backing for bright-scene legibility
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF1C1C20).copy(alpha = 0.52f),
                                    Color(0xFF0E0E12).copy(alpha = 0.68f)
                                )
                            ),
                            radius = radius
                        )

                        // Outer translucent glass ring with subtle directional light refraction
                        drawCircle(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to ringAccent.copy(alpha = if (isRecording) 0.64f else 0.46f),
                                    0.45f to Color.White.copy(alpha = 0.16f),
                                    1.0f to ringAccent.copy(alpha = if (isRecording) 0.50f else 0.28f)
                                ),
                                start = Offset(0f, 0f),
                                end = Offset(size.width, size.height)
                            ),
                            radius = ringRadius,
                            style = Stroke(width = ringStroke)
                        )

                        // Press-down tactile bezel rim illumination in Champagne Gold (#E2B144)
                        if (pressGlow > 0.01f && !isRecording) {
                            drawCircle(
                                color = ChampagneGold.copy(alpha = 0.36f * pressGlow),
                                radius = radius - 0.5.dp.toPx(),
                                style = Stroke(width = 3.2.dp.toPx())
                            )
                            drawCircle(
                                color = ChampagneGold.copy(alpha = 0.78f * pressGlow),
                                radius = ringRadius,
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                        }

                        // 1dp top-to-bottom specular optical lip
                        drawCircle(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to (if (isRecording) StuDORed else ChampagneGold).copy(alpha = 0.52f),
                                    0.38f to Color.White.copy(alpha = 0.28f),
                                    1.0f to Color.White.copy(alpha = 0.05f)
                                ),
                                startY = 0f,
                                endY = size.height
                            ),
                            radius = radius - 0.5.dp.toPx(),
                            style = Stroke(width = 1.dp.toPx())
                        )

                        // Quick 140ms sweeping specular light highlight around outer shutter ring on capture fire
                        if (sweepProgress > 0.01f && sweepProgress < 0.99f && !isRecording) {
                            val arcTopLeft = Offset(ringStroke / 2f, ringStroke / 2f)
                            val arcSize = Size(size.width - ringStroke, size.height - ringStroke)
                            val headAngle = -90f + sweepProgress * 360f
                            val fadeFactor = (1f - (sweepProgress - 0.65f).coerceAtLeast(0f) / 0.35f).coerceIn(0f, 1f)
                            drawArc(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        ChampagneGold.copy(alpha = 0.85f * fadeFactor),
                                        Color.White.copy(alpha = 0.96f * fadeFactor),
                                        Color.Transparent
                                    )
                                ),
                                startAngle = headAngle,
                                sweepAngle = 82f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        // Subtle recessed dark separation ring between outer glass housing and inner trigger
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.38f),
                            radius = radius - ringStroke - 0.5.dp.toPx(),
                            style = Stroke(width = 1.1.dp.toPx())
                        )

                        // Crisp inner specular rim inside the glass collar
                        drawCircle(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.05f)
                                )
                            ),
                            radius = radius - ringStroke,
                            style = Stroke(width = 0.7.dp.toPx())
                        )

                        // Glowing Liquid Glass Champagne Gold progress arc during Night Mode, Standard HDR, or Sports Burst capture
                        if (isNightCapturing || isHdrCapturing || isSportsBurstActive) {
                            val arcTopLeft = Offset(ringStroke / 2f, ringStroke / 2f)
                            val arcSize = Size(size.width - ringStroke, size.height - ringStroke)
                            val activeFraction = when {
                                isSportsBurstActive -> animatedSportsBurstProgress
                                isHdrCapturing -> animatedHdrProgress
                                else -> animatedNightProgress
                            }
                            val sweep = (360f * activeFraction.coerceAtLeast(0.05f)).coerceIn(18f, 360f)

                            // Soft outer Champagne Gold bloom
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(
                                        ChampagneGold.copy(alpha = 0.34f),
                                        StuDOAmber.copy(alpha = 0.46f),
                                        ChampagneGold.copy(alpha = 0.34f)
                                    )
                                ),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = ringStroke + 4.dp.toPx(), cap = StrokeCap.Round)
                            )

                            // Crisp luminous glass progress ring
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(
                                        ChampagneGold,
                                        StuDOAmber,
                                        StuDOWhite,
                                        ChampagneGold
                                    )
                                ),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = ringStroke * 0.92f, cap = StrokeCap.Round)
                            )
                        }
                    }

                    if (isNightCapturing) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .testTag("night_shutter_progress_ring")
                        )
                    } else if (isHdrCapturing) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .testTag("hdr_shutter_progress_ring")
                        )
                    } else if (isSportsBurstActive) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .testTag("sports_burst_progress_ring")
                        )
                    }

                    // Glossy inner trigger element (morphs cleanly into rounded-square Stop during active capture)
                    val triggerCornerRadius by animateDpAsState(
                        targetValue = if (isActiveCaptureStoppable) 9.dp else 34.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "trigger_corner_radius"
                    )
                    val triggerSize by animateDpAsState(
                        targetValue = if (isActiveCaptureStoppable) 32.dp else 65.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "trigger_size"
                    )
                    val isCrimsonTrigger = isVideoMode || uiState.cameraMode == CameraMode.TIMELAPSE
                    val triggerTopColor by animateColorAsState(
                        targetValue = when {
                            isVideoRecordingUnavailable -> StuDOSilverMuted.copy(alpha = 0.35f)
                            isCrimsonTrigger -> Color(0xFFEA4C42)
                            uiState.isPanoramaCapturing -> ChampagneGold
                            isNightCapturing -> Color(0xFFF6DE9C)
                            showShutterSpinner -> StuDOSilverMuted
                            isNightMode -> Color(0xFFFFF8E8)
                            else -> Color(0xFFFFFFFF)
                        },
                        label = "trigger_top_color"
                    )
                    val triggerBottomColor by animateColorAsState(
                        targetValue = when {
                            isVideoRecordingUnavailable -> StuDOSilverMuted.copy(alpha = 0.28f)
                            isCrimsonTrigger -> StuDORed
                            uiState.isPanoramaCapturing -> StuDOAmber
                            isNightCapturing -> ChampagneGold
                            showShutterSpinner -> StuDOSilverMuted.copy(alpha = 0.85f)
                            isNightMode -> Color(0xFFE7D39C)
                            else -> Color(0xFFD0D3DC)
                        },
                        label = "trigger_bottom_color"
                    )

                    val triggerShape = RoundedCornerShape(triggerCornerRadius)
                    Box(
                        modifier = Modifier
                            .size(triggerSize)
                            .graphicsLayer {
                                scaleX = innerShutterScale
                                scaleY = innerShutterScale
                            }
                            .clip(triggerShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(triggerTopColor, triggerBottomColor)
                                )
                            )
                            .drawWithCache {
                                val cr = CornerRadius(triggerCornerRadius.toPx(), triggerCornerRadius.toPx())
                                val innerSpecularRim = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (isCrimsonTrigger) 0.34f else 0.65f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.16f)
                                    )
                                )
                                onDrawWithContent {
                                    drawContent()
                                    drawRoundRect(
                                        brush = innerSpecularRim,
                                        cornerRadius = cr,
                                        style = Stroke(width = 1.dp.toPx())
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isNightCapturing -> {
                                Icon(
                                    imageVector = Icons.Default.NightsStay,
                                    contentDescription = null,
                                    tint = Color(0xFF1A1406),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            showShutterSpinner -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    color = StuDOBlack,
                                    strokeWidth = 2.5.dp
                                )
                            }
                            isNightMode -> {
                                Icon(
                                    imageVector = Icons.Default.NightsStay,
                                    contentDescription = null,
                                    tint = Color(0xFF281F08).copy(alpha = 0.86f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                if (isRecording) {
                    // Right control during recording: Microphone On/Off Mute Toggle
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .liquidGlassSurface(
                                shape = CircleShape,
                                cornerRadius = 28.dp,
                                topColor = if (!uiState.isAudioEnabled) StuDORed.copy(alpha = 0.26f) else LiquidGlassSurfaceFill,
                                bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                                borderWidth = 1.dp,
                                coolHighlightAlpha = if (!uiState.isAudioEnabled) 0.48f else 0.28f,
                                warmHighlightAlpha = 0.05f,
                                specularSheenAlpha = 0.14f,
                                activeGlowColor = if (!uiState.isAudioEnabled) StuDORed else null
                            )
                            .liquidTactileClickable {
                                onToggleAudio?.invoke()
                            }
                            .testTag("video_recording_mic_toggle_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (uiState.isAudioEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = if (uiState.isAudioEnabled) "Mute Microphone" else "Enable Microphone",
                            tint = if (uiState.isAudioEnabled) StuDOWhite.copy(alpha = 0.96f) else StuDORed,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                } else {
                    // Right: Flip Lens Switch (or Swap Cameras in Dual Capture) in Liquid Glass circular capsule
                    val lensSwitchEnabled = if (uiState.isDualCaptureMode) {
                        uiState.isDualCameraSupported &&
                            !uiState.isCapturing &&
                            !uiState.isRecordingVideo &&
                            !uiState.isDualCaptureEncoding
                    } else {
                        uiState.hasFrontCamera &&
                            uiState.hasBackCamera &&
                            !uiState.isCapturing &&
                            !uiState.isNightCapturing &&
                            !uiState.isRecordingVideo &&
                            !uiState.isTimelapseRecording &&
                            !uiState.isTimelapseEncoding &&
                            !uiState.isPanoramaCapturing &&
                            !uiState.isPanoramaStitching &&
                            !uiState.isSpotColorEncoding
                    }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .liquidGlassSurface(
                                shape = CircleShape,
                                cornerRadius = 28.dp,
                                topColor = LiquidGlassSurfaceFill,
                                bottomColor = GlassObsidianBottom.copy(alpha = 0.54f),
                                borderWidth = 1.dp,
                                coolHighlightAlpha = 0.28f,
                                warmHighlightAlpha = 0.05f,
                                specularSheenAlpha = 0.14f
                            )
                            .liquidTactileClickable(
                                enabled = lensSwitchEnabled,
                                onClick = onToggleLens
                            )
                            .testTag("lens_switch_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cameraswitch,
                            contentDescription = "Switch Camera Lens",
                            tint = if (lensSwitchEnabled) StuDOWhite.copy(alpha = 0.94f) else StuDOSilverMuted.copy(alpha = 0.40f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Recessed Liquid Glass mode selector with elastic spring-physics droplet indicator
 * and faint luminous transition trail, plus the expandable MORE mode slot.
 */
@Composable
private fun ElasticModeSelector(
    selectedMode: CameraMode,
    isMoreDrawerExpanded: Boolean,
    enabled: Boolean,
    onModeSelected: (CameraMode) -> Unit,
    onToggleMoreDrawer: () -> Unit,
    onExitMoreMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val tabBounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val activeSlotKey = if (selectedMode.isMoreDrawerMode || isMoreDrawerExpanded) {
        "MORE"
    } else {
        selectedMode.name
    }
    val activeSlotIndex = when (activeSlotKey) {
        CameraMode.PHOTO.name -> 0
        CameraMode.PORTRAIT.name -> 1
        CameraMode.NIGHT.name -> 2
        CameraMode.PRO.name -> 3
        CameraMode.VIDEO.name -> 4
        else -> 5
    }
    var previousSlotIndex by remember { mutableStateOf(activeSlotIndex) }
    var lastTapDirection by remember { mutableFloatStateOf(0f) }

    if (previousSlotIndex != activeSlotIndex) {
        lastTapDirection = if (activeSlotIndex > previousSlotIndex) 1f else -1f
        previousSlotIndex = activeSlotIndex
    }

    val targetBounds = tabBounds[activeSlotKey]
    val targetStart = targetBounds?.first ?: 0f
    val targetWidth = targetBounds?.second ?: 0f
    val targetEnd = targetStart + targetWidth

    // Damped spring physics (dampingRatio = 0.72f, stiffness = 380f) so the active pill glides
    // and subtly stretches like liquid mercury when switching modes.
    val movingRight = lastTapDirection >= 0f
    val animatedStart by animateFloatAsState(
        targetValue = targetStart,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = if (movingRight) 280f else 380f
        ),
        label = "elastic_mode_start"
    )
    val animatedEnd by animateFloatAsState(
        targetValue = targetEnd,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = if (movingRight) 380f else 280f
        ),
        label = "elastic_mode_end"
    )

    // Unified Champagne Gold highlight across PHOTO, PORTRAIT, NIGHT, PRO, VIDEO, and active MORE modes
    val activeAccent = ChampagneGold

    Box(
        modifier = modifier
            .liquidGlassRecessedTrack(
                shape = RoundedCornerShape(22.dp),
                cornerRadius = 22.dp,
                coolHighlightAlpha = 0.28f,
                warmHighlightAlpha = 0.05f
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        // Elastic droplet + faint luminous liquid-mercury trail layer
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val left = minOf(animatedStart, animatedEnd)
                    val right = maxOf(animatedStart, animatedEnd)
                    val width = (right - left).coerceAtLeast(0f)
                    if (width <= 1f || targetWidth <= 1f) return@drawBehind

                    // Faint luminous Champagne trail while stretched
                    val stretchRatio = ((width - targetWidth) / targetWidth).coerceIn(0f, 1f)
                    if (stretchRatio > 0.04f) {
                        val trailBrush = if (movingRight) {
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    activeAccent.copy(alpha = 0.16f * stretchRatio),
                                    activeAccent.copy(alpha = 0.26f * stretchRatio)
                                ),
                                startX = left,
                                endX = right
                            )
                        } else {
                            Brush.horizontalGradient(
                                colors = listOf(
                                    activeAccent.copy(alpha = 0.26f * stretchRatio),
                                    activeAccent.copy(alpha = 0.16f * stretchRatio),
                                    Color.Transparent
                                ),
                                startX = left,
                                endX = right
                            )
                        }
                        drawRoundRect(
                            brush = trailBrush,
                            topLeft = Offset(left, 0f),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                        )
                    }
                }
        ) {
            if (targetWidth > 1f) {
                val leftPx = minOf(animatedStart, animatedEnd)
                val widthPx = (maxOf(animatedStart, animatedEnd) - leftPx).coerceAtLeast(targetWidth * 0.7f)
                val widthDp = with(density) { widthPx.toDp() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(leftPx.roundToInt(), 0) }
                        .width(widthDp)
                        .height(27.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(18.dp),
                            cornerRadius = 18.dp,
                            topColor = LiquidGlassSurfaceFill,
                            bottomColor = GlassObsidianBottom.copy(alpha = 0.56f),
                            borderWidth = 1.dp,
                            coolHighlightAlpha = 0.36f,
                            warmHighlightAlpha = 0.08f,
                            specularSheenAlpha = 0.18f,
                            internalShadowAlpha = 0.16f,
                            activeGlowColor = activeAccent,
                            enableLiveBackdropBlur = false
                        )
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraMode.primaryDockModes.forEach { mode ->
                val isSelected = selectedMode == mode && !isMoreDrawerExpanded
                val tag = when (mode) {
                    CameraMode.PHOTO -> "mode_photo_button"
                    CameraMode.PORTRAIT -> "mode_portrait_button"
                    CameraMode.NIGHT -> "mode_night_button"
                    CameraMode.PRO -> "mode_pro_button"
                    CameraMode.VIDEO -> "mode_video_button"
                    else -> "mode_${mode.name.lowercase()}_button"
                }
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) ChampagneGold else StuDOSilverMuted.copy(alpha = 0.80f),
                    animationSpec = tween(160),
                    label = "mode_text_color_${mode.name}"
                )
                val interactionSource = remember { MutableInteractionSource() }
                val isTabPressed by interactionSource.collectIsPressedAsState()
                val tabScale by animateFloatAsState(
                    targetValue = if (isTabPressed && enabled) 0.94f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                    label = "mode_tab_scale_${mode.name}"
                )

                Box(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            tabBounds[mode.name] = coords.positionInParent().x to coords.size.width.toFloat()
                        }
                        .graphicsLayer {
                            scaleX = tabScale
                            scaleY = tabScale
                        }
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            enabled = enabled
                        ) {
                            onModeSelected(mode)
                        }
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                        .testTag(tag),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.displayName,
                        color = textColor,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 6th Slot: MORE drawer button or Active More Sub-Mode Champagne Gold Pill with X return button
            val isSubModeActive = selectedMode.isMoreDrawerMode
            val isMoreHighlighted = isSubModeActive || isMoreDrawerExpanded
            val moreTextColor by animateColorAsState(
                targetValue = if (isMoreHighlighted) ChampagneGold else StuDOSilverMuted.copy(alpha = 0.80f),
                animationSpec = tween(160),
                label = "mode_text_color_MORE"
            )
            val moreInteractionSource = remember { MutableInteractionSource() }
            val isMorePressed by moreInteractionSource.collectIsPressedAsState()
            val moreTabScale by animateFloatAsState(
                targetValue = if (isMorePressed && enabled) 0.94f else 1.0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "mode_tab_scale_MORE"
            )

            Row(
                modifier = Modifier
                    .onGloballyPositioned { coords ->
                        tabBounds["MORE"] = coords.positionInParent().x to coords.size.width.toFloat()
                    }
                    .graphicsLayer {
                        scaleX = moreTabScale
                        scaleY = moreTabScale
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(
                        interactionSource = moreInteractionSource,
                        indication = null,
                        enabled = enabled
                    ) {
                        onToggleMoreDrawer()
                    }
                    .padding(
                        start = 6.dp,
                        end = if (isSubModeActive) 4.dp else 6.dp,
                        top = 5.dp,
                        bottom = 5.dp
                    )
                    .testTag("mode_more_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (isSubModeActive) selectedMode.displayName else stringResource(R.string.mode_more),
                    color = moreTextColor,
                    fontFamily = PlusJakartaSansFontFamily,
                    fontWeight = if (isMoreHighlighted) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    softWrap = false
                )

                if (isSubModeActive) {
                    val exitCd = stringResource(R.string.more_mode_exit_cd, selectedMode.displayName)
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(ChampagneGold.copy(alpha = 0.18f))
                            .clickable(enabled = enabled) {
                                onExitMoreMode()
                            }
                            .testTag("more_mode_exit_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = exitCd,
                            tint = ChampagneGold,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }
            }
        }
    }
}
