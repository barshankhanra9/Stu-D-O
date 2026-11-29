package com.example.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CameraUiState
import com.example.model.VideoCodecOption
import com.example.model.VideoFpsOption
import com.example.model.VideoQualityOption
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.GlassCoolBlueSpecular
import com.example.ui.theme.GlassObsidianBottom
import com.example.ui.theme.LiquidGlassSurfaceFill
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SettingsCategoryHeaderStyle
import com.example.ui.theme.StuDORed
import com.example.ui.theme.StuDOSilver
import com.example.ui.theme.StuDOSilverMuted
import com.example.ui.theme.StuDOWhite

@Composable
fun VideoSettingsPanel(
    uiState: CameraUiState,
    onSelectQuality: (VideoQualityOption) -> Unit,
    onSelectFps: (VideoFpsOption) -> Unit,
    onSelectCodec: (VideoCodecOption) -> Unit,
    onToggleStabilization: () -> Unit,
    onToggleAudio: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val availableQualities = uiState.supportedVideoQualities.ifEmpty {
        listOf(VideoQualityOption.QUALITY_1080P, VideoQualityOption.QUALITY_720P)
    }
    val availableFps = (uiState.supportedFpsPerQuality[uiState.videoQuality] ?: uiState.supportedVideoFps)
        .ifEmpty { listOf(VideoFpsOption.FPS_AUTO, VideoFpsOption.FPS_30) }
    val availableCodecs = uiState.supportedVideoCodecs.ifEmpty {
        listOf(VideoCodecOption.H264)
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
            .testTag("video_settings_panel")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header Row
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
                        imageVector = Icons.Default.Videocam,
                        contentDescription = "Video Settings",
                        tint = ChampagneGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "VIDEO SETTINGS",
                        style = SettingsCategoryHeaderStyle.copy(color = StuDOWhite)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .liquidGlassChipSurface(
                            shape = CircleShape,
                            cornerRadius = 13.dp
                        )
                        .liquidTactileClickable(role = Role.Button, onClick = onClose)
                        .testTag("video_settings_close_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Video Settings",
                        tint = StuDOSilver,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            // Row 1: Supported Resolutions (Sliding Liquid Pill)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.width(102.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StuDOGlyphIcon(
                        glyph = StuDOSettingGlyph.VIDEO_RESOLUTION,
                        tint = StuDOSilver,
                        size = 15.dp,
                        contentDescription = "Resolution"
                    )
                    Text(
                        text = "RESOLUTION",
                        color = StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                }

                SlidingLiquidPillSelector(
                    options = availableQualities,
                    selectedOption = uiState.videoQuality,
                    labelProvider = { it.shortLabel },
                    onSelect = onSelectQuality,
                    useMonospace = true,
                    accentColor = ChampagneGold,
                    fontSize = 10.5.sp,
                    trackCornerRadius = 15.dp,
                    pillHeight = 28.dp,
                    itemTagProvider = { "video_panel_quality_${it.name.lowercase()}" },
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 2: Dynamically Verified Framerate (FPS) per selected resolution
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.width(102.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StuDOGlyphIcon(
                        glyph = StuDOSettingGlyph.FRAMERATE,
                        tint = StuDOSilver,
                        size = 15.dp,
                        contentDescription = "Framerate"
                    )
                    Text(
                        text = "FPS",
                        color = StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                }

                SlidingLiquidPillSelector(
                    options = availableFps,
                    selectedOption = uiState.videoFps,
                    labelProvider = { it.shortLabel },
                    onSelect = onSelectFps,
                    useMonospace = true,
                    accentColor = ChampagneGold,
                    fontSize = 10.5.sp,
                    trackCornerRadius = 15.dp,
                    pillHeight = 28.dp,
                    itemTagProvider = { "video_panel_fps_${it.name.lowercase()}" },
                    modifier = Modifier.weight(1f)
                )
            }

            // Row 3: Genuinely Supported MP4 Codecs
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
                        glyph = StuDOSettingGlyph.HEVC_CODEC,
                        tint = StuDOSilver,
                        size = 15.dp,
                        contentDescription = "Video Codec"
                    )
                    Text(
                        text = "CODEC",
                        color = StuDOSilver,
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                }

                SlidingLiquidPillSelector(
                    options = availableCodecs,
                    selectedOption = uiState.videoCodec,
                    labelProvider = { it.shortLabel },
                    onSelect = onSelectCodec,
                    useMonospace = true,
                    accentColor = GlassCoolBlueSpecular,
                    fontSize = 10.5.sp,
                    trackCornerRadius = 15.dp,
                    pillHeight = 28.dp,
                    itemTagProvider = { "video_panel_codec_${it.name.lowercase()}" },
                    modifier = if (availableCodecs.size == 1) {
                        Modifier.widthIn(max = 100.dp)
                    } else {
                        Modifier.width(168.dp)
                    }
                )
            }

            // Row 4: Stabilization & Audio Quick Toggles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isVideoStabilizationSupported) {
                    val eisOn = uiState.isVideoStabilizationEnabled
                    Box(
                        modifier = Modifier
                            .liquidGlassChipSurface(
                                shape = RoundedCornerShape(12.dp),
                                cornerRadius = 12.dp,
                                isActive = eisOn,
                                accentColor = ChampagneGold,
                                activeFillAlpha = 0.20f
                            )
                            .liquidTactileClickable(role = Role.Switch, onClick = onToggleStabilization)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("video_panel_eis_toggle"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StuDOGlyphIcon(
                                glyph = StuDOSettingGlyph.EIS_STABILIZATION,
                                tint = if (eisOn) ChampagneGold else StuDOSilver,
                                size = 14.dp,
                                contentDescription = "Electronic Video Stabilization"
                            )
                            Text(
                                text = if (eisOn) "EIS ON" else "EIS OFF",
                                color = if (eisOn) ChampagneGold else StuDOSilverMuted,
                                fontFamily = PlusJakartaSansFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                        }
                    }
                }

                val micOn = uiState.isAudioEnabled
                Box(
                    modifier = Modifier
                        .liquidGlassChipSurface(
                            shape = RoundedCornerShape(12.dp),
                            cornerRadius = 12.dp,
                            isActive = micOn,
                            accentColor = if (micOn) ChampagneGold else StuDORed,
                            activeFillAlpha = 0.20f
                        )
                        .liquidTactileClickable(role = Role.Switch, onClick = onToggleAudio)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("video_panel_mic_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (micOn) {
                            StuDOGlyphIcon(
                                glyph = StuDOSettingGlyph.RECORD_AUDIO,
                                tint = ChampagneGold,
                                size = 14.dp,
                                contentDescription = "Microphone On"
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.MicOff,
                                contentDescription = "Microphone Muted",
                                tint = StuDORed,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (micOn) "MIC ON" else "MIC MUTED",
                            color = if (micOn) StuDOWhite else StuDORed,
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                    }
                }
            }
        }
    }
}

