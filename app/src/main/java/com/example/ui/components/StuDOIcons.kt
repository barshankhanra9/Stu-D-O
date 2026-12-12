package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.GridOption
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Uniform 1.5dp-stroke optical iconography for STU•D•O settings & HUD controls.
 */
enum class StuDOSettingGlyph {
    PHOTO_RESOLUTION,
    FILE_FORMAT,
    HDR,
    WATERMARK,
    VIDEO_RESOLUTION,
    FRAMERATE,
    EIS_STABILIZATION,
    RECORD_AUDIO,
    HEVC_CODEC,
    FRAMING_GRID,
    ASPECT_RATIO,
    CAPTURE_TIMER,
    HORIZON_LEVEL,
    RECYCLE_BIN,
    SELFIE_MIRROR,
    VOLUME_BUTTONS,
    SHUTTER_SOUND,
    CAPTURE_PRIORITY,
    PROCESSING_ENGINE,
    RGB_HISTOGRAM,
    SAVE_LOCATION,
    KEEP_AWAKE,
    HAPTICS,
    ADVANCED_TUNING,
    INFO
}

@Composable
fun StuDOGlyphIcon(
    glyph: StuDOSettingGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    contentDescription: String? = null
) {
    val semModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semModifier.size(size)) {
        val strokePx = 1.5.dp.toPx()
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = this.size.width
        val h = this.size.height
        val pad = strokePx * 0.9f
        val left = pad
        val top = pad
        val right = w - pad
        val bottom = h - pad
        val uw = (right - left).coerceAtLeast(1f)
        val uh = (bottom - top).coerceAtLeast(1f)
        val cx = w * 0.5f
        val cy = h * 0.5f

        when (glyph) {
            StuDOSettingGlyph.PHOTO_RESOLUTION -> {
                // Viewfinder crop frame with high-res inner corner brackets
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top + uh * 0.1f),
                    size = Size(uw, uh * 0.8f),
                    cornerRadius = CornerRadius(uw * 0.14f, uw * 0.14f),
                    style = stroke
                )
                val b = uw * 0.2f
                drawLine(tint, Offset(left + uw * 0.22f, top + uh * 0.30f), Offset(left + uw * 0.22f + b, top + uh * 0.30f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(left + uw * 0.22f, top + uh * 0.30f), Offset(left + uw * 0.22f, top + uh * 0.30f + b), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right - uw * 0.22f, bottom - uh * 0.30f), Offset(right - uw * 0.22f - b, bottom - uh * 0.30f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right - uw * 0.22f, bottom - uh * 0.30f), Offset(right - uw * 0.22f, bottom - uh * 0.30f - b), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.FILE_FORMAT -> {
                // Film/sensor negative sheet with corner fold & sensor grid dot
                val fold = uw * 0.26f
                val path = Path().apply {
                    moveTo(left + uw * 0.12f, top)
                    lineTo(right - fold, top)
                    lineTo(right, top + fold)
                    lineTo(right, bottom)
                    lineTo(left + uw * 0.12f, bottom)
                    close()
                }
                drawPath(path, tint, style = stroke)
                drawLine(tint, Offset(right - fold, top), Offset(right - fold, top + fold), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right - fold, top + fold), Offset(right, top + fold), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = uw * 0.13f, center = Offset(cx + uw * 0.04f, cy + uh * 0.12f), style = stroke)
            }

            StuDOSettingGlyph.HDR -> {
                // Three stacked exposure exposure layers (shadow, mid, highlight)
                val path = Path().apply {
                    moveTo(cx, top + uh * 0.08f)
                    lineTo(right, top + uh * 0.34f)
                    lineTo(cx, top + uh * 0.60f)
                    lineTo(left, top + uh * 0.34f)
                    close()
                }
                drawPath(path, tint, style = stroke)
                drawLine(tint, Offset(left + uw * 0.08f, top + uh * 0.56f), Offset(cx, top + uh * 0.80f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx, top + uh * 0.80f), Offset(right - uw * 0.08f, top + uh * 0.56f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(left + uw * 0.14f, top + uh * 0.74f), Offset(cx, bottom), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx, bottom), Offset(right - uw * 0.14f, top + uh * 0.74f), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.WATERMARK -> {
                // Studio photo frame with signature bar at bottom
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top + uh * 0.06f),
                    size = Size(uw, uh * 0.88f),
                    cornerRadius = CornerRadius(uw * 0.14f, uw * 0.14f),
                    style = stroke
                )
                drawLine(tint, Offset(left, bottom - uh * 0.28f), Offset(right, bottom - uh * 0.28f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = uw * 0.10f, center = Offset(left + uw * 0.28f, top + uh * 0.34f), style = stroke)
            }

            StuDOSettingGlyph.VIDEO_RESOLUTION -> {
                // Cinema camera body + lens cone
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top + uh * 0.20f),
                    size = Size(uw * 0.68f, uh * 0.60f),
                    cornerRadius = CornerRadius(uw * 0.12f, uw * 0.12f),
                    style = stroke
                )
                val cone = Path().apply {
                    moveTo(left + uw * 0.68f, cy - uh * 0.10f)
                    lineTo(right, top + uh * 0.24f)
                    lineTo(right, bottom - uh * 0.24f)
                    lineTo(left + uw * 0.68f, cy + uh * 0.10f)
                    close()
                }
                drawPath(cone, tint, style = stroke)
            }

            StuDOSettingGlyph.FRAMERATE -> {
                // Motion cadence frames / shutter wheel
                drawCircle(tint, radius = uw * 0.44f, center = Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx, cy), Offset(cx + uw * 0.22f, cy - uh * 0.18f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy), Offset(cx, cy + uh * 0.22f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = strokePx * 0.65f, center = Offset(cx, cy))
            }

            StuDOSettingGlyph.EIS_STABILIZATION -> {
                // Gimbal / floating stabilized sensor frame
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left + uw * 0.20f, top + uh * 0.20f),
                    size = Size(uw * 0.60f, uh * 0.60f),
                    cornerRadius = CornerRadius(uw * 0.10f, uw * 0.10f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 140f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(left, top + uh * 0.08f),
                    size = Size(uw, uh * 0.84f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = -40f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(left, top + uh * 0.08f),
                    size = Size(uw, uh * 0.84f),
                    style = stroke
                )
            }

            StuDOSettingGlyph.RECORD_AUDIO -> {
                // Condenser microphone capsule & cradle
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(cx - uw * 0.16f, top),
                    size = Size(uw * 0.32f, uh * 0.56f),
                    cornerRadius = CornerRadius(uw * 0.16f, uw * 0.16f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - uw * 0.30f, top + uh * 0.18f),
                    size = Size(uw * 0.60f, uh * 0.54f),
                    style = stroke
                )
                drawLine(tint, Offset(cx, top + uh * 0.72f), Offset(cx, bottom), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx - uw * 0.20f, bottom), Offset(cx + uw * 0.20f, bottom), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.HEVC_CODEC -> {
                // Isometric codec compression cube
                val path = Path().apply {
                    moveTo(cx, top)
                    lineTo(right - uw * 0.06f, top + uh * 0.26f)
                    lineTo(right - uw * 0.06f, bottom - uh * 0.26f)
                    lineTo(cx, bottom)
                    lineTo(left + uw * 0.06f, bottom - uh * 0.26f)
                    lineTo(left + uw * 0.06f, top + uh * 0.26f)
                    close()
                }
                drawPath(path, tint, style = stroke)
                drawLine(tint, Offset(left + uw * 0.06f, top + uh * 0.26f), Offset(cx, cy), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right - uw * 0.06f, top + uh * 0.26f), Offset(cx, cy), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy), Offset(cx, bottom), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.FRAMING_GRID -> {
                // Clean 3x3 rule-of-thirds grid
                drawRoundRect(tint, Offset(left, top), Size(uw, uh), CornerRadius(uw * 0.12f, uw * 0.12f), style = stroke)
                drawLine(tint, Offset(left + uw * 0.34f, top), Offset(left + uw * 0.34f, bottom), strokePx * 0.9f)
                drawLine(tint, Offset(left + uw * 0.66f, top), Offset(left + uw * 0.66f, bottom), strokePx * 0.9f)
                drawLine(tint, Offset(left, top + uh * 0.34f), Offset(right, top + uh * 0.34f), strokePx * 0.9f)
                drawLine(tint, Offset(left, top + uh * 0.66f), Offset(right, top + uh * 0.66f), strokePx * 0.9f)
            }

            StuDOSettingGlyph.ASPECT_RATIO -> {
                // Outer wide frame + nested 1:1 square
                drawRoundRect(tint, Offset(left, top + uh * 0.14f), Size(uw, uh * 0.72f), CornerRadius(uw * 0.12f, uw * 0.12f), style = stroke)
                drawRect(tint, Offset(left + uw * 0.22f, top + uh * 0.26f), Size(uw * 0.56f, uh * 0.48f), style = Stroke(strokePx * 0.85f))
            }

            StuDOSettingGlyph.CAPTURE_TIMER -> {
                // Precision stopwatch
                drawLine(tint, Offset(cx - uw * 0.14f, top), Offset(cx + uw * 0.14f, top), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = uw * 0.40f, center = Offset(cx, cy + uh * 0.08f), style = stroke)
                drawLine(tint, Offset(cx, cy + uh * 0.08f), Offset(cx + uw * 0.18f, cy - uh * 0.08f), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.HORIZON_LEVEL -> {
                // Optical horizon line with center pitch ring & wings
                drawLine(tint, Offset(left, cy), Offset(cx - uw * 0.18f, cy), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx + uw * 0.18f, cy), Offset(right, cy), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = uw * 0.14f, center = Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(left + uw * 0.18f, cy - uh * 0.24f), Offset(right - uw * 0.18f, cy - uh * 0.24f), strokePx * 0.85f, StrokeCap.Round)
            }

            StuDOSettingGlyph.RECYCLE_BIN -> {
                // Recovery bin with circular restore arrow hint
                drawLine(tint, Offset(left + uw * 0.10f, top + uh * 0.22f), Offset(right - uw * 0.10f, top + uh * 0.22f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx - uw * 0.14f, top + uh * 0.08f), Offset(cx + uw * 0.14f, top + uh * 0.08f), strokePx, StrokeCap.Round)
                val body = Path().apply {
                    moveTo(left + uw * 0.20f, top + uh * 0.22f)
                    lineTo(left + uw * 0.26f, bottom)
                    lineTo(right - uw * 0.26f, bottom)
                    lineTo(right - uw * 0.20f, top + uh * 0.22f)
                }
                drawPath(body, tint, style = stroke)
                drawLine(tint, Offset(cx, top + uh * 0.42f), Offset(cx, bottom - uh * 0.22f), strokePx * 0.9f, StrokeCap.Round)
            }

            StuDOSettingGlyph.SELFIE_MIRROR -> {
                // Vertical mirror axis with opposing symmetric triangles
                drawLine(tint, Offset(cx, top), Offset(cx, bottom), strokePx, StrokeCap.Round)
                val leftTri = Path().apply {
                    moveTo(left + uw * 0.04f, cy)
                    lineTo(cx - uw * 0.16f, top + uh * 0.22f)
                    lineTo(cx - uw * 0.16f, bottom - uh * 0.22f)
                    close()
                }
                val rightTri = Path().apply {
                    moveTo(right - uw * 0.04f, cy)
                    lineTo(cx + uw * 0.16f, top + uh * 0.22f)
                    lineTo(cx + uw * 0.16f, bottom - uh * 0.22f)
                    close()
                }
                drawPath(leftTri, tint, style = stroke)
                drawPath(rightTri, tint, style = stroke)
            }

            StuDOSettingGlyph.VOLUME_BUTTONS -> {
                // Phone edge silhouette with side hardware rocker buttons
                drawRoundRect(tint, Offset(left + uw * 0.22f, top), Size(uw * 0.56f, uh), CornerRadius(uw * 0.12f, uw * 0.12f), style = stroke)
                drawLine(tint, Offset(right - uw * 0.08f, top + uh * 0.22f), Offset(right - uw * 0.08f, top + uh * 0.42f), strokePx * 1.15f, StrokeCap.Round)
                drawLine(tint, Offset(right - uw * 0.08f, top + uh * 0.54f), Offset(right - uw * 0.08f, top + uh * 0.74f), strokePx * 1.15f, StrokeCap.Round)
            }

            StuDOSettingGlyph.SHUTTER_SOUND -> {
                // Speaker cone + twin acoustic waves
                val speaker = Path().apply {
                    moveTo(left + uw * 0.06f, cy - uh * 0.14f)
                    lineTo(left + uw * 0.26f, cy - uh * 0.14f)
                    lineTo(cx + uw * 0.02f, top + uh * 0.14f)
                    lineTo(cx + uw * 0.02f, bottom - uh * 0.14f)
                    lineTo(left + uw * 0.26f, cy + uh * 0.14f)
                    lineTo(left + uw * 0.06f, cy + uh * 0.14f)
                    close()
                }
                drawPath(speaker, tint, style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(cx + uw * 0.02f, cy - uh * 0.22f), Size(uw * 0.28f, uh * 0.44f), style = stroke)
                drawArc(tint, -48f, 96f, false, Offset(cx + uw * 0.04f, cy - uh * 0.36f), Size(uw * 0.42f, uh * 0.72f), style = stroke)
            }

            StuDOSettingGlyph.CAPTURE_PRIORITY -> {
                // Speedometer / optical telemetry gauge
                drawArc(
                    color = tint,
                    startAngle = 145f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(left, top + uh * 0.08f),
                    size = Size(uw, uh * 0.88f),
                    style = stroke
                )
                drawLine(tint, Offset(cx, cy + uh * 0.08f), Offset(cx + uw * 0.24f, cy - uh * 0.16f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = strokePx * 0.8f, center = Offset(cx, cy + uh * 0.08f))
            }

            StuDOSettingGlyph.PROCESSING_ENGINE -> {
                // ISP processor die with edge pins
                drawRoundRect(tint, Offset(left + uw * 0.20f, top + uh * 0.20f), Size(uw * 0.60f, uh * 0.60f), CornerRadius(uw * 0.10f, uw * 0.10f), style = stroke)
                drawRect(tint, Offset(left + uw * 0.36f, top + uh * 0.36f), Size(uw * 0.28f, uh * 0.28f), style = stroke)
                for (k in listOf(0.36f, 0.64f)) {
                    drawLine(tint, Offset(left + uw * k, top), Offset(left + uw * k, top + uh * 0.18f), strokePx, StrokeCap.Round)
                    drawLine(tint, Offset(left + uw * k, bottom - uh * 0.18f), Offset(left + uw * k, bottom), strokePx, StrokeCap.Round)
                    drawLine(tint, Offset(left, top + uh * k), Offset(left + uw * 0.18f, top + uh * k), strokePx, StrokeCap.Round)
                    drawLine(tint, Offset(right - uw * 0.18f, top + uh * k), Offset(right, top + uh * k), strokePx, StrokeCap.Round)
                }
            }

            StuDOSettingGlyph.RGB_HISTOGRAM -> {
                // Smooth luminance / RGB exposure waveform
                val wave = Path().apply {
                    moveTo(left, bottom - uh * 0.12f)
                    cubicTo(
                        left + uw * 0.18f, bottom - uh * 0.12f,
                        left + uw * 0.22f, top + uh * 0.12f,
                        left + uw * 0.38f, top + uh * 0.26f
                    )
                    cubicTo(
                        left + uw * 0.52f, top + uh * 0.40f,
                        left + uw * 0.58f, top + uh * 0.04f,
                        left + uw * 0.72f, top + uh * 0.16f
                    )
                    cubicTo(
                        left + uw * 0.84f, top + uh * 0.28f,
                        left + uw * 0.90f, bottom - uh * 0.14f,
                        right, bottom - uh * 0.12f
                    )
                }
                drawPath(wave, tint, style = stroke)
                drawLine(tint.copy(alpha = 0.45f), Offset(left, bottom - uh * 0.04f), Offset(right, bottom - uh * 0.04f), strokePx * 0.8f, StrokeCap.Round)
            }

            StuDOSettingGlyph.SAVE_LOCATION -> {
                // Precision GPS pin
                val pin = Path().apply {
                    moveTo(cx, bottom)
                    cubicTo(left + uw * 0.06f, cy + uh * 0.10f, left + uw * 0.12f, top, cx, top)
                    cubicTo(right - uw * 0.12f, top, right - uw * 0.06f, cy + uh * 0.10f, cx, bottom)
                }
                drawPath(pin, tint, style = stroke)
                drawCircle(tint, radius = uw * 0.13f, center = Offset(cx, top + uh * 0.34f), style = stroke)
            }

            StuDOSettingGlyph.KEEP_AWAKE -> {
                // Radiant display sun
                drawCircle(tint, radius = uw * 0.22f, center = Offset(cx, cy), style = stroke)
                val innerR = uw * 0.34f
                val outerR = uw * 0.47f
                for (i in 0 until 8) {
                    val rad = (i * 45.0) * PI / 180.0
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    drawLine(
                        color = tint,
                        start = Offset(cx + innerR * cosA, cy + innerR * sinA),
                        end = Offset(cx + outerR * cosA, cy + outerR * sinA),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                }
            }

            StuDOSettingGlyph.HAPTICS -> {
                // Smartphone tactile pulse waves
                drawRoundRect(tint, Offset(cx - uw * 0.20f, top + uh * 0.08f), Size(uw * 0.40f, uh * 0.84f), CornerRadius(uw * 0.09f, uw * 0.09f), style = stroke)
                drawLine(tint, Offset(left + uw * 0.06f, top + uh * 0.32f), Offset(left, top + uh * 0.50f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(left, top + uh * 0.50f), Offset(left + uw * 0.06f, top + uh * 0.68f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right - uw * 0.06f, top + uh * 0.32f), Offset(right, top + uh * 0.50f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(right, top + uh * 0.50f), Offset(right - uw * 0.06f, top + uh * 0.68f), strokePx, StrokeCap.Round)
            }

            StuDOSettingGlyph.ADVANCED_TUNING -> {
                // Precision sliders / faders icon
                for (idx in 0..2) {
                    val y = top + uh * (0.20f + idx * 0.30f)
                    val knobX = left + uw * when (idx) {
                        0 -> 0.34f
                        1 -> 0.68f
                        else -> 0.46f
                    }
                    drawLine(tint, Offset(left, y), Offset(knobX - uw * 0.10f, y), strokePx, StrokeCap.Round)
                    drawLine(tint, Offset(knobX + uw * 0.10f, y), Offset(right, y), strokePx, StrokeCap.Round)
                    drawCircle(tint, radius = uw * 0.09f, center = Offset(knobX, y), style = stroke)
                }
            }

            StuDOSettingGlyph.INFO -> {
                drawCircle(tint, radius = uw * 0.46f, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = strokePx * 0.65f, center = Offset(cx, top + uh * 0.28f))
                drawLine(tint, Offset(cx, top + uh * 0.46f), Offset(cx, bottom - uh * 0.24f), strokePx, StrokeCap.Round)
            }
        }
    }
}

/**
 * Miniature visual composition preview inside each horizontal Framing Grid pill.
 */
@Composable
fun FramingGridPreviewGlyph(
    grid: GridOption,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(width = 24.dp, height = 18.dp)) {
        val strokePx = 1.dp.toPx()
        val w = size.width
        val h = size.height
        val pad = strokePx * 0.5f
        val innerW = (w - pad * 2f).coerceAtLeast(1f)
        val innerH = (h - pad * 2f).coerceAtLeast(1f)

        // Subtle miniature viewfinder frame
        drawRoundRect(
            color = tint.copy(alpha = 0.55f),
            topLeft = Offset(pad, pad),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = strokePx)
        )

        val lineColor = tint
        val thin = 0.9.dp.toPx()

        when (grid) {
            GridOption.OFF -> {
                drawLine(
                    color = tint.copy(alpha = 0.65f),
                    start = Offset(pad + 3.dp.toPx(), h - pad - 3.dp.toPx()),
                    end = Offset(w - pad - 3.dp.toPx(), pad + 3.dp.toPx()),
                    strokeWidth = thin,
                    cap = StrokeCap.Round
                )
            }
            GridOption.THIRDS -> {
                drawThirdsOrQuadGrid(3, pad, innerW, innerH, lineColor, thin)
            }
            GridOption.FOUR_BY_FOUR -> {
                drawThirdsOrQuadGrid(4, pad, innerW, innerH, lineColor, thin)
            }
            GridOption.DIAGONAL -> {
                drawLine(lineColor, Offset(pad, pad), Offset(w - pad, h - pad), thin)
                drawLine(lineColor, Offset(w - pad, pad), Offset(pad, h - pad), thin)
            }
            GridOption.GOLDEN_RATIO -> {
                val p1 = 0.382f
                val p2 = 0.618f
                drawLine(lineColor, Offset(pad + innerW * p1, pad), Offset(pad + innerW * p1, h - pad), thin)
                drawLine(lineColor, Offset(pad + innerW * p2, pad), Offset(pad + innerW * p2, h - pad), thin)
                drawLine(lineColor, Offset(pad, pad + innerH * p1), Offset(w - pad, pad + innerH * p1), thin)
                drawLine(lineColor, Offset(pad, pad + innerH * p2), Offset(w - pad, pad + innerH * p2), thin)
            }
            GridOption.GOLDEN_SPIRAL -> {
                val divX = pad + innerW * 0.618f
                drawLine(lineColor.copy(alpha = 0.6f), Offset(divX, pad), Offset(divX, h - pad), thin * 0.8f)
                drawArc(
                    color = lineColor,
                    startAngle = 180f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(pad + innerW * 0.14f, pad + innerH * 0.14f),
                    size = Size(innerW * 0.72f, innerH * 0.72f),
                    style = Stroke(width = thin, cap = StrokeCap.Round)
                )
            }
            GridOption.SQUARE -> {
                val sq = minOf(innerW, innerH) * 0.82f
                drawRect(
                    color = lineColor,
                    topLeft = Offset((w - sq) * 0.5f, (h - sq) * 0.5f),
                    size = Size(sq, sq),
                    style = Stroke(width = thin)
                )
            }
            GridOption.CENTER_CROSS -> {
                val cx = w * 0.5f
                val cy = h * 0.5f
                drawLine(lineColor, Offset(cx, pad + 2.dp.toPx()), Offset(cx, h - pad - 2.dp.toPx()), thin, StrokeCap.Round)
                drawLine(lineColor, Offset(pad + 3.dp.toPx(), cy), Offset(w - pad - 3.dp.toPx(), cy), thin, StrokeCap.Round)
            }
            GridOption.CINEMA_239 -> {
                drawLine(lineColor, Offset(pad, pad + innerH * 0.24f), Offset(w - pad, pad + innerH * 0.24f), thin)
                drawLine(lineColor, Offset(pad, h - pad - innerH * 0.24f), Offset(w - pad, h - pad - innerH * 0.24f), thin)
            }
        }
    }
}

private fun DrawScope.drawThirdsOrQuadGrid(
    divisions: Int,
    pad: Float,
    innerW: Float,
    innerH: Float,
    color: Color,
    strokeWidth: Float
) {
    for (i in 1 until divisions) {
        val x = pad + innerW * (i.toFloat() / divisions)
        val y = pad + innerH * (i.toFloat() / divisions)
        drawLine(color, Offset(x, pad), Offset(x, pad + innerH), strokeWidth)
        drawLine(color, Offset(pad, y), Offset(pad + innerW, y), strokeWidth)
    }
}

enum class MoreModeGlyph {
    PANORAMA,
    TIMELAPSE,
    SLOW_MO,
    DUAL_CAM_PHOTO,
    DUAL_CAM_VIDEO,
    SPOT_COLOR_PHOTO,
    SPOT_COLOR_VIDEO,
    SPORTS
}

/**
 * Crisp 1.5dp-stroke optical glyphs for the 3x3 Liquid Glass MORE mode drawer.
 */
@Composable
fun MoreModeGlyphIcon(
    glyph: MoreModeGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    contentDescription: String? = null
) {
    val semModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semModifier.size(size)) {
        val strokePx = 1.5.dp.toPx()
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = this.size.width
        val h = this.size.height
        val pad = strokePx * 0.9f
        val left = pad
        val top = pad
        val right = w - pad
        val bottom = h - pad
        val uw = (right - left).coerceAtLeast(1f)
        val uh = (bottom - top).coerceAtLeast(1f)
        val cx = w * 0.5f
        val cy = h * 0.5f

        when (glyph) {
            MoreModeGlyph.PANORAMA -> {
                // Curved wide-sweep panoramic frame with horizon sweep cue
                val path = Path().apply {
                    moveTo(left, top + uh * 0.16f)
                    quadraticTo(cx, top + uh * 0.34f, right, top + uh * 0.16f)
                    lineTo(right, bottom - uh * 0.16f)
                    quadraticTo(cx, bottom - uh * 0.34f, left, bottom - uh * 0.16f)
                    close()
                }
                drawPath(path, tint, style = stroke)
                drawLine(
                    color = tint.copy(alpha = 0.7f),
                    start = Offset(left + uw * 0.22f, cy),
                    end = Offset(right - uw * 0.22f, cy),
                    strokeWidth = strokePx * 0.85f,
                    cap = StrokeCap.Round
                )
            }

            MoreModeGlyph.TIMELAPSE -> {
                // Partial interval sweep arc + center clock hand & tick marks
                drawArc(
                    color = tint,
                    startAngle = -60f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(left + uw * 0.06f, top + uh * 0.06f),
                    size = Size(uw * 0.88f, uh * 0.88f),
                    style = stroke
                )
                // Arrowhead at end of arc
                drawLine(
                    tint,
                    Offset(cx - uw * 0.14f, top + uh * 0.14f),
                    Offset(cx + uw * 0.06f, top + uh * 0.07f),
                    strokePx,
                    StrokeCap.Round
                )
                drawLine(
                    tint,
                    Offset(cx - uw * 0.04f, top + uh * 0.26f),
                    Offset(cx + uw * 0.06f, top + uh * 0.07f),
                    strokePx,
                    StrokeCap.Round
                )
                drawLine(tint, Offset(cx, cy), Offset(cx, cy - uh * 0.22f), strokePx, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy), Offset(cx + uw * 0.18f, cy + uh * 0.10f), strokePx, StrokeCap.Round)
                drawCircle(tint, radius = strokePx * 0.7f, center = Offset(cx, cy))
            }

            MoreModeGlyph.SLOW_MO -> {
                // Trailing motion cadence rings + play/shutter droplet
                drawArc(
                    color = tint.copy(alpha = 0.45f),
                    startAngle = 115f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(left, top + uh * 0.12f),
                    size = Size(uw * 0.76f, uh * 0.76f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = uw * 0.34f,
                    center = Offset(cx + uw * 0.10f, cy),
                    style = stroke
                )
                val tri = Path().apply {
                    moveTo(cx + uw * 0.02f, cy - uh * 0.14f)
                    lineTo(cx + uw * 0.24f, cy)
                    lineTo(cx + uw * 0.02f, cy + uh * 0.14f)
                    close()
                }
                drawPath(tri, tint, style = stroke)
            }

            MoreModeGlyph.DUAL_CAM_PHOTO -> {
                // Overlapping dual viewfinders (rear + front PiP card) with shutter aperture dot
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top + uh * 0.08f),
                    size = Size(uw * 0.68f, uh * 0.68f),
                    cornerRadius = CornerRadius(uw * 0.14f, uw * 0.14f),
                    style = stroke
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(right - uw * 0.56f, bottom - uh * 0.56f),
                    size = Size(uw * 0.56f, uh * 0.56f),
                    cornerRadius = CornerRadius(uw * 0.12f, uw * 0.12f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = uw * 0.10f,
                    center = Offset(right - uw * 0.28f, bottom - uh * 0.28f),
                    style = stroke
                )
            }

            MoreModeGlyph.DUAL_CAM_VIDEO -> {
                // Split dual camera cinema frame with recording lens ring & play triangle
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(left, top + uh * 0.10f),
                    size = Size(uw, uh * 0.80f),
                    cornerRadius = CornerRadius(uw * 0.14f, uw * 0.14f),
                    style = stroke
                )
                drawLine(
                    color = tint.copy(alpha = 0.72f),
                    start = Offset(cx, top + uh * 0.12f),
                    end = Offset(cx, bottom - uh * 0.12f),
                    strokeWidth = strokePx * 0.9f,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = tint,
                    radius = uw * 0.11f,
                    center = Offset(left + uw * 0.26f, cy),
                    style = stroke
                )
                val playTri = Path().apply {
                    moveTo(cx + uw * 0.14f, cy - uh * 0.13f)
                    lineTo(cx + uw * 0.34f, cy)
                    lineTo(cx + uw * 0.14f, cy + uh * 0.13f)
                    close()
                }
                drawPath(playTri, tint, style = stroke)
            }

            MoreModeGlyph.SPOT_COLOR_PHOTO -> {
                // Precision monochrome ring + isolated chromatic droplet core
                drawCircle(
                    color = tint.copy(alpha = 0.65f),
                    radius = uw * 0.44f,
                    center = Offset(cx, cy),
                    style = stroke
                )
                val drop = Path().apply {
                    moveTo(cx, top + uh * 0.20f)
                    cubicTo(
                        cx + uw * 0.22f, cy - uh * 0.02f,
                        cx + uw * 0.22f, bottom - uh * 0.22f,
                        cx, bottom - uh * 0.20f
                    )
                    cubicTo(
                        cx - uw * 0.22f, bottom - uh * 0.22f,
                        cx - uw * 0.22f, cy - uh * 0.02f,
                        cx, top + uh * 0.20f
                    )
                    close()
                }
                drawPath(drop, tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = strokePx * 0.85f,
                    center = Offset(cx, cy + uh * 0.08f)
                )
            }

            MoreModeGlyph.SPOT_COLOR_VIDEO -> {
                // Cine frame with selective color aperture droplet & play mark
                drawRoundRect(
                    color = tint.copy(alpha = 0.78f),
                    topLeft = Offset(left, top + uh * 0.12f),
                    size = Size(uw, uh * 0.76f),
                    cornerRadius = CornerRadius(uw * 0.14f, uw * 0.14f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = uw * 0.22f,
                    center = Offset(left + uw * 0.36f, cy),
                    style = stroke
                )
                val tri = Path().apply {
                    moveTo(right - uw * 0.30f, cy - uh * 0.13f)
                    lineTo(right - uw * 0.13f, cy)
                    lineTo(right - uw * 0.30f, cy + uh * 0.13f)
                    close()
                }
                drawPath(tri, tint, style = stroke)
            }

            MoreModeGlyph.SPORTS -> {
                // Crisp 1.5dp motion/action glyph: trailing speed lines + high-velocity action bolt
                drawLine(
                    color = tint.copy(alpha = 0.55f),
                    start = Offset(left, top + uh * 0.24f),
                    end = Offset(left + uw * 0.24f, top + uh * 0.24f),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint.copy(alpha = 0.72f),
                    start = Offset(left, cy),
                    end = Offset(left + uw * 0.30f, cy),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint.copy(alpha = 0.55f),
                    start = Offset(left, bottom - uh * 0.24f),
                    end = Offset(left + uw * 0.20f, bottom - uh * 0.24f),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                val bolt = Path().apply {
                    moveTo(cx + uw * 0.16f, top + uh * 0.08f)
                    lineTo(cx - uw * 0.10f, cy + uh * 0.02f)
                    lineTo(cx + uw * 0.08f, cy + uh * 0.02f)
                    lineTo(cx - uw * 0.02f, bottom - uh * 0.08f)
                    lineTo(right - uw * 0.02f, cy - uh * 0.06f)
                    lineTo(cx + uw * 0.12f, cy - uh * 0.06f)
                    close()
                }
                drawPath(bolt, tint, style = stroke)
            }
        }
    }
}

