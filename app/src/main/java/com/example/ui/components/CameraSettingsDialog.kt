package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.model.CameraMode
import com.example.model.CameraUiState
import com.example.model.CaptureAspectRatio
import com.example.model.CapturePriority
import com.example.model.CaptureTimer
import com.example.model.GridOption
import com.example.model.OemEnhancementMode
import com.example.model.PhotoResolution
import com.example.model.RawCaptureMode
import com.example.model.SettingsUiState
import com.example.model.VideoCodecOption
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.model.VolumeKeyAction
import com.example.model.WatermarkCacheLimit
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import com.example.model.toSettingsUiState
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SettingsCategoryHeaderStyle
import com.example.ui.theme.StuDOBlack
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val DialogBackdropFallback = Color(0xFF0A0B10)
private val HeaderDividerColor = Color.White.copy(alpha = 0.10f)
private val ListContentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp)

@Composable
fun CameraSettingsDialog(
    uiState: CameraUiState,
    onDismiss: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLevel: () -> Unit,
    onSelectGrid: (GridOption) -> Unit,
    onToggleShutterSound: () -> Unit,
    onSelectTimer: (CaptureTimer) -> Unit,
    onSetCustomTimerSeconds: (Int) -> Unit = {},
    onSelectAspectRatio: (CaptureAspectRatio) -> Unit,
    // Pro Photo settings
    onSelectPhotoResolution: (PhotoResolution) -> Unit,
    onSelectCapturePriority: (CapturePriority) -> Unit = {},
    onSelectRawCaptureMode: (RawCaptureMode) -> Unit,
    onToggleHdr: () -> Unit,
    onToggleWatermark: () -> Unit,
    onOpenWatermarkStudio: () -> Unit = {},
    onSetPostCaptureWatermarkEditing: (Boolean, WatermarkCacheLimit?) -> Unit = { _, _ -> },
    onSetWatermarkCacheLimit: (WatermarkCacheLimit) -> Unit = {},
    onClearAllPrivateOriginals: () -> Unit = {},
    onSelectWatermarkStyle: (WatermarkStyle) -> Unit = {},
    onSetWatermarkCustomText: (String) -> Unit = {},
    onSelectWatermarkPosition: (WatermarkPosition) -> Unit = {},
    // Pro Video settings
    onSelectVideoQuality: (VideoQualityOption) -> Unit,
    onSelectVideoCodec: (VideoCodecOption) -> Unit,
    onSelectVideoFps: (VideoFpsOption) -> Unit = {},
    onToggleVideoStabilization: () -> Unit = {},
    onToggleAudio: () -> Unit = {},
    // General & Hardware settings
    onToggleSelfieMirror: () -> Unit,
    onToggleSaveLocation: (Boolean) -> Unit,
    onToggleHapticFeedback: () -> Unit,
    onToggleKeepScreenAwake: () -> Unit,
    onSelectVolumeKeyAction: (VolumeKeyAction) -> Unit,
    onSelectOemEnhancementMode: (OemEnhancementMode) -> Unit = {},
    onOpenRecycleBin: () -> Unit = {},
    onToggleStuDOBin: () -> Unit = {},
    onVersionTapped: () -> Unit,
    backdropSnapshot: Bitmap? = null,
    onContentComposed: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val settingsState = remember(uiState) { uiState.toSettingsUiState() }
    CameraSettingsDialog(
        settingsState = settingsState,
        onDismiss = onDismiss,
        onToggleHistogram = onToggleHistogram,
        onToggleLevel = onToggleLevel,
        onSelectGrid = onSelectGrid,
        onToggleShutterSound = onToggleShutterSound,
        onSelectTimer = onSelectTimer,
        onSetCustomTimerSeconds = onSetCustomTimerSeconds,
        onSelectAspectRatio = onSelectAspectRatio,
        onSelectPhotoResolution = onSelectPhotoResolution,
        onSelectCapturePriority = onSelectCapturePriority,
        onSelectRawCaptureMode = onSelectRawCaptureMode,
        onToggleHdr = onToggleHdr,
        onToggleWatermark = onToggleWatermark,
        onOpenWatermarkStudio = onOpenWatermarkStudio,
        onSetPostCaptureWatermarkEditing = onSetPostCaptureWatermarkEditing,
        onSetWatermarkCacheLimit = onSetWatermarkCacheLimit,
        onClearAllPrivateOriginals = onClearAllPrivateOriginals,
        onSelectVideoQuality = onSelectVideoQuality,
        onSelectVideoCodec = onSelectVideoCodec,
        onSelectVideoFps = onSelectVideoFps,
        onToggleVideoStabilization = onToggleVideoStabilization,
        onToggleAudio = onToggleAudio,
        onToggleSelfieMirror = onToggleSelfieMirror,
        onToggleSaveLocation = onToggleSaveLocation,
        onToggleHapticFeedback = onToggleHapticFeedback,
        onToggleKeepScreenAwake = onToggleKeepScreenAwake,
        onSelectVolumeKeyAction = onSelectVolumeKeyAction,
        onSelectOemEnhancementMode = onSelectOemEnhancementMode,
        onOpenRecycleBin = onOpenRecycleBin,
        onToggleStuDOBin = onToggleStuDOBin,
        onVersionTapped = onVersionTapped,
        backdropSnapshot = backdropSnapshot,
        onContentComposed = onContentComposed,
        modifier = modifier
    )
}

@Composable
fun CameraSettingsDialog(
    settingsState: SettingsUiState,
    onDismiss: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLevel: () -> Unit,
    onSelectGrid: (GridOption) -> Unit,
    onToggleShutterSound: () -> Unit,
    onSelectTimer: (CaptureTimer) -> Unit,
    onSetCustomTimerSeconds: (Int) -> Unit = {},
    onSelectAspectRatio: (CaptureAspectRatio) -> Unit,
    // Pro Photo settings
    onSelectPhotoResolution: (PhotoResolution) -> Unit,
    onSelectCapturePriority: (CapturePriority) -> Unit = {},
    onSelectRawCaptureMode: (RawCaptureMode) -> Unit,
    onToggleHdr: () -> Unit,
    onToggleWatermark: () -> Unit,
    onOpenWatermarkStudio: () -> Unit = {},
    onSetPostCaptureWatermarkEditing: (Boolean, WatermarkCacheLimit?) -> Unit = { _, _ -> },
    onSetWatermarkCacheLimit: (WatermarkCacheLimit) -> Unit = {},
    onClearAllPrivateOriginals: () -> Unit = {},
    // Pro Video settings
    onSelectVideoQuality: (VideoQualityOption) -> Unit,
    onSelectVideoCodec: (VideoCodecOption) -> Unit,
    onSelectVideoFps: (VideoFpsOption) -> Unit = {},
    onToggleVideoStabilization: () -> Unit = {},
    onToggleAudio: () -> Unit = {},
    // General & Hardware settings
    onToggleSelfieMirror: () -> Unit,
    onToggleSaveLocation: (Boolean) -> Unit,
    onToggleHapticFeedback: () -> Unit,
    onToggleKeepScreenAwake: () -> Unit,
    onSelectVolumeKeyAction: (VolumeKeyAction) -> Unit,
    onSelectOemEnhancementMode: (OemEnhancementMode) -> Unit = {},
    onOpenRecycleBin: () -> Unit = {},
    onToggleStuDOBin: () -> Unit = {},
    onVersionTapped: () -> Unit,
    backdropSnapshot: Bitmap? = null,
    onContentComposed: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    onContentComposed?.invoke()
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val isScrollInProgress = remember(listState) { { listState.isScrollInProgress } }

    var activeInfoTopic by remember { mutableStateOf<SettingsInfoTopic?>(null) }
    var isAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && activeInfoTopic != null) {
            activeInfoTopic = null
        }
    }

    BackHandler(enabled = activeInfoTopic != null) {
        activeInfoTopic = null
    }

    // Zero-lag static backdrop: blur 1/8th-resolution viewfinder snapshot ONCE off-thread
    var blurredBackdropImage by remember(backdropSnapshot) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(backdropSnapshot) {
        if (backdropSnapshot != null && !backdropSnapshot.isRecycled) {
            val blurred = withContext(Dispatchers.Default) {
                runCatching {
                    val bmp = blurSnapshotBitmap(backdropSnapshot, radius = 14)
                    bmp.prepareToDraw()
                    bmp.asImageBitmap()
                }.getOrNull()
            }
            blurredBackdropImage = blurred
        } else {
            blurredBackdropImage = null
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val isGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        onToggleSaveLocation(isGranted)
    }

    // Pre-warm the watermark preview cache in the background when idle
    LaunchedEffect(settingsState.watermarkConfig) {
        if (settingsState.watermarkConfig.isEnabled &&
            WatermarkPreviewCache.get(settingsState.watermarkConfig) == null
        ) {
            if (listState.isScrollInProgress) {
                snapshotFlow { listState.isScrollInProgress }.first { !it }
            }
            delay(50L)
            if (listState.isScrollInProgress) {
                snapshotFlow { listState.isScrollInProgress }.first { !it }
            }
            WatermarkPreviewCache.getOrRender(context, settingsState.watermarkConfig)
        }
    }

    val handleSaveLocationChange = remember(context, locationPermissionLauncher, onToggleSaveLocation) {
        { enable: Boolean ->
            if (enable) {
                val hasFine = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

                if (hasFine || hasCoarse) {
                    onToggleSaveLocation(true)
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            } else {
                onToggleSaveLocation(false)
            }
        }
    }

    val handleToggleVideoStabilization = remember(onToggleVideoStabilization) { { _: Boolean -> onToggleVideoStabilization() } }
    val handleToggleAudio = remember(onToggleAudio) { { _: Boolean -> onToggleAudio() } }
    val handleSelectVideoCodec = remember(onSelectVideoCodec) {
        { isHevc: Boolean ->
            onSelectVideoCodec(if (isHevc) VideoCodecOption.HEVC else VideoCodecOption.H264)
        }
    }
    val handleToggleSelfieMirror = remember(onToggleSelfieMirror) { { _: Boolean -> onToggleSelfieMirror() } }
    val handleToggleKeepScreenAwake = remember(onToggleKeepScreenAwake) { { _: Boolean -> onToggleKeepScreenAwake() } }
    val handleToggleHapticFeedback = remember(onToggleHapticFeedback) { { _: Boolean -> onToggleHapticFeedback() } }
    val handleToggleHistogram = remember(onToggleHistogram) { { _: Boolean -> onToggleHistogram() } }
    val handleToggleLevel = remember(onToggleLevel) { { _: Boolean -> onToggleLevel() } }
    val handleToggleShutterSound = remember(onToggleShutterSound) { { _: Boolean -> onToggleShutterSound() } }
    val handleToggleStuDOBin = remember(onToggleStuDOBin) { { _: Boolean -> onToggleStuDOBin() } }
    val handleShowInfo = remember { { topic: SettingsInfoTopic -> activeInfoTopic = topic } }

    val sharedSwitchColors = SwitchDefaults.colors(
        checkedThumbColor = StuDOBlack,
        checkedTrackColor = ChampagneGold,
        uncheckedThumbColor = StuDOSilver,
        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
        uncheckedBorderColor = Color.White.copy(alpha = 0.20f)
    )

    CompositionLocalProvider(
        LocalSettingsSwitchColors provides sharedSwitchColors,
        LocalStuDOHapticsEnabled provides settingsState.isHapticFeedbackEnabled
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(DialogBackdropFallback)
                .pointerInput(Unit) {
                    // Prevent stray taps/gestures from reaching underlying viewfinder
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                }
                .then(
                    if (activeInfoTopic != null) {
                        Modifier.pointerInput(activeInfoTopic) {
                            awaitPointerEventScope {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial
                                )
                                val startPos = down.position
                                val touchSlop = viewConfiguration.touchSlop
                                var movedPastSlop = false
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (!movedPastSlop) {
                                            change.consume()
                                            activeInfoTopic = null
                                        }
                                        break
                                    }
                                    if ((change.position - startPos).getDistance() > touchSlop) {
                                        movedPastSlop = true
                                        activeInfoTopic = null
                                        break
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
                .testTag("settings_dialog_surface")
        ) {
            // Static blurred 1/8th viewfinder snapshot + dark ambient gradient overlay (zero live shader cost)
            blurredBackdropImage?.let { img ->
                Image(
                    bitmap = img,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("settings_static_blurred_backdrop")
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val topAlpha = if (blurredBackdropImage != null) 0.68f else 0.94f
                        val midAlpha = if (blurredBackdropImage != null) 0.78f else 0.98f
                        val botAlpha = if (blurredBackdropImage != null) 0.88f else 1.0f
                        val ambientScrim = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF0C0D14).copy(alpha = topAlpha),
                                0.45f to Color(0xFF090A10).copy(alpha = midAlpha),
                                1.0f to Color(0xFF06070B).copy(alpha = botAlpha)
                            )
                        )
                        val champagneAmbientGlow = Brush.radialGradient(
                            colors = listOf(
                                ChampagneGold.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.82f, size.height * 0.12f),
                            radius = maxOf(size.width, size.height) * 0.55f
                        )
                        onDrawBehind {
                            drawRect(brush = ambientScrim)
                            drawRect(brush = champagneAmbientGlow)
                        }
                    }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Sticky Compact Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StuDOLogo(
                            size = 28.dp,
                            isDarkTheme = true,
                            contentDescription = "StuDO Logo"
                        )
                        Text(
                            text = "SETTINGS",
                            color = StuDOWhite,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .liquidTactileClickable(role = Role.Button, onClick = onOpenRecycleBin)
                                .testTag("settings_header_bin_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .liquidGlassChipSurface(
                                        shape = CircleShape,
                                        cornerRadius = 18.dp,
                                        isActive = settingsState.binCount > 0,
                                        accentColor = ChampagneGold
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = if (settingsState.binCount > 0) {
                                        "Open StuDO Bin (${settingsState.binCount})"
                                    } else {
                                        "Open StuDO Bin"
                                    },
                                    tint = if (settingsState.binCount > 0) ChampagneGold else StuDOWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (settingsState.binCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .background(color = ChampagneGold, shape = RoundedCornerShape(6.dp))
                                        .padding(horizontal = 3.5.dp, vertical = 1.dp)
                                        .testTag("settings_header_bin_badge"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (settingsState.binCount > 99) "99+" else "${settingsState.binCount}",
                                        color = StuDOBlack,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .liquidGlassChipSurface(
                                    shape = CircleShape,
                                    cornerRadius = 18.dp,
                                    isActive = false
                                )
                                .liquidTactileClickable(role = Role.Button, onClick = onDismiss)
                                .testTag("settings_close_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close settings",
                                tint = StuDOWhite,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = HeaderDividerColor,
                    thickness = 0.8.dp
                )

                LazyColumn(
                    state = listState,
                    flingBehavior = ScrollableDefaults.flingBehavior(),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("settings_lazy_column"),
                    contentPadding = ListContentPadding,
                    verticalArrangement = Arrangement.Top
                ) {
                    // =====================================================
                    // 1. PHOTO
                    // =====================================================
                    item(key = "hdr_photo", contentType = "section_header") {
                        SettingsSectionHeader(title = "PHOTO")
                    }

                    item(key = "card_photo_resolution", contentType = "segmented_card") {
                        PhotoResolutionCompactCard(
                            availableOptions = settingsState.availableResolutionOptions,
                            selectedResolution = settingsState.photoResolution,
                            isUhrSupported = settingsState.isUhrSupportedOnCurrentLens,
                            uhrMegapixels = settingsState.uhrMegapixels,
                            onSelectResolution = onSelectPhotoResolution,
                            onShowInfo = handleShowInfo
                        )
                    }

                    if (settingsState.isRawSupportedOnCurrentLens &&
                        settingsState.cameraMode != CameraMode.PORTRAIT &&
                        settingsState.cameraMode != CameraMode.NIGHT &&
                        !settingsState.cameraMode.isMoreDrawerMode
                    ) {
                        item(key = "card_raw_capture", contentType = "segmented_card") {
                            RawCaptureCard(
                                rawCaptureMode = settingsState.rawCaptureMode,
                                onSelectRawMode = onSelectRawCaptureMode,
                                onShowInfo = handleShowInfo
                            )
                        }
                    }

                    if (settingsState.cameraMode == CameraMode.PHOTO) {
                        item(key = "card_hdr", contentType = "switch_row_single") {
                            HdrSwitchCard(
                                isHdrEnabled = settingsState.isHdrEnabled,
                                onToggleHdr = onToggleHdr,
                                onShowInfo = handleShowInfo
                            )
                        }
                    }

                    item(key = "card_watermark", contentType = "watermark_card") {
                        WatermarkCard(
                            watermarkConfig = settingsState.watermarkConfig,
                            isPostCaptureWatermarkEditingEnabled = settingsState.isPostCaptureWatermarkEditingEnabled,
                            isWatermarkCacheLimitConfigured = settingsState.isWatermarkCacheLimitConfigured,
                            watermarkCacheLimit = settingsState.watermarkCacheLimit,
                            storageStats = settingsState.privateOriginalStorageStats,
                            onToggleWatermark = onToggleWatermark,
                            onOpenWatermarkStudio = onOpenWatermarkStudio,
                            onSetPostCaptureWatermarkEditing = onSetPostCaptureWatermarkEditing,
                            onSetWatermarkCacheLimit = onSetWatermarkCacheLimit,
                            onClearAllPrivateOriginals = onClearAllPrivateOriginals,
                            onShowInfo = handleShowInfo,
                            isScrollInProgress = isScrollInProgress
                        )
                    }

                    // =====================================================
                    // 2. VIDEO
                    // =====================================================
                    item(key = "hdr_video", contentType = "section_header") {
                        SettingsSectionHeader(title = "VIDEO")
                    }

                    item(key = "card_video_quality", contentType = "segmented_card") {
                        VideoQualityCard(
                            supportedQualities = settingsState.supportedVideoQualities,
                            selectedQuality = settingsState.videoQuality,
                            onSelectQuality = onSelectVideoQuality,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(key = "card_video_fps", contentType = "segmented_card") {
                        VideoFpsCard(
                            supportedFps = settingsState.supportedVideoFps,
                            selectedFps = settingsState.videoFps,
                            onSelectFps = onSelectVideoFps,
                            onShowInfo = handleShowInfo
                        )
                    }

                    if (settingsState.isVideoStabilizationSupported) {
                        item(
                            key = "switch_video_eis",
                            contentType = if (settingsState.isVideoStabilizationEnabled) "switch_row_on" else "switch_row_off"
                        ) {
                            GroupedSwitchItem(
                                glyph = StuDOSettingGlyph.EIS_STABILIZATION,
                                title = "Electronic Video Stabilization (EIS)",
                                infoTopic = SettingsInfoTopic.EIS,
                                onShowInfo = handleShowInfo,
                                isChecked = settingsState.isVideoStabilizationEnabled,
                                onCheckedChange = handleToggleVideoStabilization,
                                testTag = "settings_toggle_video_stabilization",
                                groupPosition = CardGroupPosition.TOP
                            )
                        }
                    }

                    item(
                        key = "switch_video_audio",
                        contentType = if (settingsState.isAudioEnabled) "switch_row_on" else "switch_row_off"
                    ) {
                        GroupedSwitchItem(
                            glyph = StuDOSettingGlyph.RECORD_AUDIO,
                            title = "Record Audio",
                            infoTopic = SettingsInfoTopic.RECORD_AUDIO,
                            onShowInfo = handleShowInfo,
                            isChecked = settingsState.isAudioEnabled,
                            onCheckedChange = handleToggleAudio,
                            testTag = "settings_toggle_video_audio",
                            groupPosition = if (settingsState.isVideoStabilizationSupported) CardGroupPosition.BOTTOM else CardGroupPosition.SINGLE
                        )
                    }

                    // =====================================================
                    // 3. VIEWFINDER & TOOLS
                    // =====================================================
                    item(key = "hdr_viewfinder_tools", contentType = "section_header") {
                        SettingsSectionHeader(title = "VIEWFINDER & TOOLS")
                    }

                    item(key = "card_framing_grid", contentType = "grid_horizontal_card") {
                        FramingGridCard(
                            selectedGrid = settingsState.selectedGrid,
                            onSelectGrid = onSelectGrid,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(key = "card_aspect_ratio", contentType = "segmented_card") {
                        AspectRatioCard(
                            selectedRatio = settingsState.aspectRatio,
                            onSelectAspectRatio = onSelectAspectRatio,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(key = "card_capture_timer", contentType = "segmented_card") {
                        CaptureTimerCard(
                            selectedTimer = settingsState.selectedTimer,
                            onSelectTimer = onSelectTimer,
                            customTimerSeconds = settingsState.customTimerSeconds,
                            onSetCustomTimerSeconds = onSetCustomTimerSeconds,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(
                        key = "switch_hud_level",
                        contentType = if (settingsState.isLevelIndicatorEnabled) "switch_row_on" else "switch_row_off"
                    ) {
                        GroupedSwitchItem(
                            glyph = StuDOSettingGlyph.HORIZON_LEVEL,
                            title = "Horizon Level Indicator",
                            infoTopic = SettingsInfoTopic.HORIZON_LEVEL,
                            onShowInfo = handleShowInfo,
                            isChecked = settingsState.isLevelIndicatorEnabled,
                            onCheckedChange = handleToggleLevel,
                            testTag = "settings_toggle_level",
                            groupPosition = CardGroupPosition.SINGLE
                        )
                    }

                    // =====================================================
                    // 4. GENERAL & STORAGE
                    // =====================================================
                    item(key = "hdr_general_storage", contentType = "section_header") {
                        SettingsSectionHeader(title = "GENERAL & STORAGE")
                    }

                    item(
                        key = "card_recycle_bin",
                        contentType = if (settingsState.isStuDOBinEnabled) "switch_row_on" else "switch_row_off"
                    ) {
                        RecycleBinSettingsCard(
                            isStuDOBinEnabled = settingsState.isStuDOBinEnabled,
                            onToggleStuDOBin = handleToggleStuDOBin,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(
                        key = "switch_selfie_mirror",
                        contentType = if (settingsState.isSelfieMirrorEnabled) "switch_row_on" else "switch_row_off"
                    ) {
                        GroupedSwitchItem(
                            glyph = StuDOSettingGlyph.SELFIE_MIRROR,
                            title = "Mirror Front Camera Selfies",
                            infoTopic = SettingsInfoTopic.SELFIE_MIRROR,
                            onShowInfo = handleShowInfo,
                            isChecked = settingsState.isSelfieMirrorEnabled,
                            onCheckedChange = handleToggleSelfieMirror,
                            testTag = "settings_toggle_selfie_mirror",
                            groupPosition = CardGroupPosition.SINGLE
                        )
                    }

                    item(key = "card_volume_key", contentType = "segmented_card") {
                        VolumeKeyCard(
                            volumeKeyAction = settingsState.volumeKeyAction,
                            onSelectVolumeKeyAction = onSelectVolumeKeyAction,
                            onShowInfo = handleShowInfo
                        )
                    }

                    item(
                        key = "switch_hud_sound",
                        contentType = if (settingsState.isShutterSoundEnabled) "switch_row_on" else "switch_row_off"
                    ) {
                        GroupedSwitchItem(
                            glyph = StuDOSettingGlyph.SHUTTER_SOUND,
                            title = "Shutter Click Sound",
                            infoTopic = SettingsInfoTopic.SHUTTER_SOUND,
                            onShowInfo = handleShowInfo,
                            isChecked = settingsState.isShutterSoundEnabled,
                            onCheckedChange = handleToggleShutterSound,
                            testTag = "settings_toggle_sound",
                            groupPosition = CardGroupPosition.SINGLE
                        )
                    }

                    // =====================================================
                    // 5. ADVANCED SETTINGS (Collapsible Accordion)
                    // =====================================================
                    item(key = "advanced_settings_accordion", contentType = "accordion") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .animateContentSize(
                                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f)
                                )
                        ) {
                            val chevronRotation by animateFloatAsState(
                                targetValue = if (isAdvancedExpanded) 180f else 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                                label = "advanced_chevron_rotation"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .liquidGlassSurface(
                                        shape = RoundedCornerShape(22.dp),
                                        cornerRadius = 22.dp,
                                        topColor = LiquidGlassSurfaceFill,
                                        bottomColor = Color(0xFF141418).copy(alpha = 0.68f),
                                        activeGlowColor = if (isAdvancedExpanded) ChampagneGold else null
                                    )
                                    .liquidTactileClickable(role = Role.Button) {
                                        isAdvancedExpanded = !isAdvancedExpanded
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                    .testTag("settings_advanced_accordion_header"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    StuDOGlyphIcon(
                                        glyph = StuDOSettingGlyph.ADVANCED_TUNING,
                                        tint = ChampagneGold,
                                        size = 18.dp,
                                        contentDescription = "Advanced Settings"
                                    )
                                    Text(
                                        text = "ADVANCED SETTINGS",
                                        style = SettingsCategoryHeaderStyle
                                    )
                                }

                                val isPhotoModeForAdvanced = settingsState.cameraMode == CameraMode.PHOTO
                                val advancedCount = if (isPhotoModeForAdvanced) 8 else 7
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (isAdvancedExpanded) "HIDE" else "$advancedCount ITEMS",
                                        color = StuDOSilverMuted,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = if (isAdvancedExpanded) "Collapse Advanced Settings" else "Expand Advanced Settings",
                                        tint = ChampagneGold,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer { rotationZ = chevronRotation }
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = isAdvancedExpanded,
                                enter = expandVertically(tween(240)) + fadeIn(tween(200)),
                                exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_advanced_accordion_content")
                                ) {
                                    if (settingsState.cameraMode == CameraMode.PHOTO) {
                                        CapturePriorityCard(
                                            selectedPriority = settingsState.capturePriority,
                                            actualConfiguredSize = settingsState.actualConfiguredResolution,
                                            onSelectPriority = onSelectCapturePriority,
                                            onShowInfo = handleShowInfo
                                        )
                                    }

                                    OemEnhancementCard(
                                        activeAdapterName = settingsState.activeOemAdapterName,
                                        oemEnhancementMode = settingsState.oemEnhancementMode,
                                        onSelectMode = onSelectOemEnhancementMode,
                                        onShowInfo = handleShowInfo
                                    )

                                    val supportsHevc = settingsState.supportedVideoCodecs.contains(VideoCodecOption.HEVC)
                                    if (supportsHevc) {
                                        GroupedSwitchItem(
                                            glyph = StuDOSettingGlyph.HEVC_CODEC,
                                            title = "High Efficiency Video (H.265 / HEVC)",
                                            infoTopic = SettingsInfoTopic.HEVC_CODEC,
                                            onShowInfo = handleShowInfo,
                                            isChecked = settingsState.videoCodec == VideoCodecOption.HEVC,
                                            onCheckedChange = handleSelectVideoCodec,
                                            testTag = "settings_toggle_video_codec",
                                            groupPosition = CardGroupPosition.TOP
                                        )
                                    } else {
                                        GroupedInfoItem(
                                            glyph = StuDOSettingGlyph.HEVC_CODEC,
                                            title = "Video Codec: H.264 / AVC",
                                            badgeText = "AVC",
                                            infoTopic = SettingsInfoTopic.HEVC_CODEC,
                                            onShowInfo = handleShowInfo,
                                            testTag = "settings_info_video_codec",
                                            groupPosition = CardGroupPosition.TOP
                                        )
                                    }

                                    GroupedSwitchItem(
                                        glyph = StuDOSettingGlyph.RGB_HISTOGRAM,
                                        title = "Live RGB Histogram",
                                        infoTopic = SettingsInfoTopic.RGB_HISTOGRAM,
                                        onShowInfo = handleShowInfo,
                                        isChecked = settingsState.isHistogramEnabled,
                                        onCheckedChange = handleToggleHistogram,
                                        testTag = "settings_toggle_histogram",
                                        groupPosition = CardGroupPosition.MIDDLE
                                    )

                                    GroupedSwitchItem(
                                        glyph = StuDOSettingGlyph.SAVE_LOCATION,
                                        title = "Save Location (Geotagging)",
                                        infoTopic = SettingsInfoTopic.SAVE_LOCATION,
                                        onShowInfo = handleShowInfo,
                                        isChecked = settingsState.isSaveLocationEnabled,
                                        onCheckedChange = handleSaveLocationChange,
                                        testTag = "settings_toggle_save_location",
                                        groupPosition = CardGroupPosition.MIDDLE
                                    )

                                    GroupedSwitchItem(
                                        glyph = StuDOSettingGlyph.KEEP_AWAKE,
                                        title = "Keep Screen Awake",
                                        infoTopic = SettingsInfoTopic.KEEP_AWAKE,
                                        onShowInfo = handleShowInfo,
                                        isChecked = settingsState.isKeepScreenAwakeEnabled,
                                        onCheckedChange = handleToggleKeepScreenAwake,
                                        testTag = "settings_toggle_screen_awake",
                                        groupPosition = CardGroupPosition.MIDDLE
                                    )

                                    GroupedSwitchItem(
                                        glyph = StuDOSettingGlyph.HAPTICS,
                                        title = "Haptic Feedback",
                                        infoTopic = SettingsInfoTopic.HAPTICS,
                                        onShowInfo = handleShowInfo,
                                        isChecked = settingsState.isHapticFeedbackEnabled,
                                        onCheckedChange = handleToggleHapticFeedback,
                                        testTag = "settings_toggle_haptics",
                                        groupPosition = CardGroupPosition.BOTTOM
                                    )

                                    AboutHardwareCard(
                                        onVersionTapped = onVersionTapped,
                                        onShowInfo = handleShowInfo
                                    )
                                }
                            }
                        }
                    }

                    item(key = "settings_long_press_tip", contentType = "footer_tip") {
                        Text(
                            text = "Tip: Press & hold any setting title for details",
                            color = StuDOSilverMuted.copy(alpha = 0.52f),
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp)
                                .testTag("settings_long_press_tip")
                        )
                    }

                    item(key = "settings_bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }

            // Floating frosted Liquid Glass detail card (long-press any setting title)
            AnimatedVisibility(
                visible = activeInfoTopic != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                activeInfoTopic?.let { topic ->
                    SettingsInfoModalOverlay(
                        topic = topic,
                        settingsState = settingsState,
                        onDismiss = { activeInfoTopic = null }
                    )
                }
            }
        }
    }
}
