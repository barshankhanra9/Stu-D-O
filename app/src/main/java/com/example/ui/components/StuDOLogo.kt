package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ObsidianDeep

/**
 * Reusable theme-aware StuDO monoline "S + Dot" brand emblem in anodized obsidian
 * and Liquid Glass Champagne Gold framing.
 */
@Composable
fun StuDOLogo(
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    showBadgeBackdrop: Boolean = false,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    contentDescription: String? = "StuDO Logo"
) {
    val shape = if (showBadgeBackdrop) RoundedCornerShape(size * 0.24f) else CircleShape
    val shadowColor = if (isDarkTheme) {
        ChampagneGold.copy(alpha = 0.18f)
    } else {
        Color(0xFF0B0B0E).copy(alpha = 0.26f)
    }
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.28f),
            ChampagneGold.copy(alpha = 0.42f),
            Color.White.copy(alpha = 0.08f)
        ),
        start = Offset.Zero,
        end = Offset.Infinite
    )
    val glassSheenBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.10f),
            Color.Transparent,
            ChampagneGold.copy(alpha = 0.05f)
        ),
        start = Offset.Zero,
        end = Offset.Infinite
    )
    val ambientGlowColor = if (isDarkTheme) {
        ChampagneGold.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                if (ambientGlowColor.alpha > 0f && !showBadgeBackdrop) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(ambientGlowColor, Color.Transparent),
                            center = center,
                            radius = this.size.minDimension * 0.62f
                        ),
                        radius = this.size.minDimension * 0.62f
                    )
                }
            }
            .padding(if (showBadgeBackdrop) 0.dp else (size * 0.03f).coerceAtLeast(0.5.dp))
            .shadow(
                elevation = if (size >= 64.dp) 10.dp else 4.dp,
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(shape)
            .background(ObsidianDeep, shape)
            .testTag("studo_theme_logo"),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_studo_monoline_mark),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding((size * 0.16f).coerceAtLeast(3.dp))
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(glassSheenBrush)
                .border(
                    width = if (size >= 64.dp) 1.25.dp else 0.8.dp,
                    brush = borderBrush,
                    shape = shape
                )
        )
    }
}
