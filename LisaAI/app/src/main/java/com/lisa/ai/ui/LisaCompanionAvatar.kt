package com.lisa.ai.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaLipSyncSource
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Smart editorial-style Lisa companion portrait:
 * breathing, blinking, subtle head/hand gestures, lip-synced wave pulse while speaking
 * and a calm listening ring. Drawn natively with Compose Canvas (no photos / no stock art).
 */
@Composable
fun LisaCompanionAvatar(
    motionState: LisaMotionState,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 270.dp,
    onTap: (() -> Unit)? = null,
) {
    val mode = motionState.mode
    val speaking = mode == LisaMotionMode.SPEAKING || mode == LisaMotionMode.DANCE
    val listening = mode == LisaMotionMode.LISTENING
    val infinite = rememberInfiniteTransition(label = "lisa_companion")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    LisaMotionMode.DANCE -> 700
                    LisaMotionMode.SPEAKING -> 1100
                    LisaMotionMode.LISTENING -> 1900
                    else -> 3600
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_companion_phase",
    )
    val blinkClock by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_companion_blink",
    )
    val blinkProgress = if (blinkClock in 0.90f..0.955f) {
        sin(((blinkClock - 0.90f) / 0.055f) * PI).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val eyeOpen = 1f - blinkProgress * 0.94f
    val breath = sin(phase) * 0.5f + 0.5f
    val headTilt = sin(phase * 0.5f) * 1.6f + if (speaking) sin(phase * 2f) * 1.1f else 0f
    val waveAngle = when {
        speaking -> sin(phase * 2f) * 11f
        listening -> sin(phase) * 4f
        mode == LisaMotionMode.DANCE -> sin(phase * 2f) * 16f
        else -> sin(phase * 0.5f) * 1.5f
    }
    val mouthOpen = when {
        mode == LisaMotionMode.DANCE -> 0.45f + 0.55f * abs(sin(phase * 3f))
        speaking -> 0.2f + 0.8f * abs(sin(phase * 3.1f))
        listening -> 0.05f
        else -> 0f
    }
    val raise = when (mode) {
        LisaMotionMode.SPEAKING, LisaMotionMode.DANCE -> 0.95f
        LisaMotionMode.LISTENING -> 0.62f
        else -> 0.14f + 0.04f * breath
    }

    Box(
        modifier = modifier
            .size(avatarSize)
            .graphicsLayer {
                translationY = (breath - 0.5f) * 7f * density
                rotationZ = headTilt
                transformOrigin = TransformOrigin(0.5f, 0.78f)
            }
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val min = size.minDimension

            // Soft warm backdrop glow.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFD79A).copy(alpha = 0.48f),
                        Color(0xFFFFE9C9).copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.52f),
                    radius = min * 0.62f,
                ),
                radius = min * 0.62f,
                center = Offset(w * 0.5f, h * 0.52f),
            )

            // Calm listening rings + halo orbit.
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = min * 0.40f,
                center = Offset(w * 0.5f, h * 0.5f),
                style = Stroke(width = min * 0.012f),
            )
            drawCircle(
                color = LisaPalette.Blue.copy(alpha = if (listening) 0.45f else 0.18f),
                radius = min * 0.43f + sin(phase * 2f) * min * 0.006f,
                center = Offset(w * 0.5f, h * 0.5f),
                style = Stroke(width = min * 0.008f),
            )
            if (listening) {
                repeat(3) { ring ->
                    val progress = ((phase / (2f * PI).toFloat()) + ring / 3f) % 1f
                    drawCircle(
                        color = LisaPalette.Blue.copy(alpha = (1f - progress) * 0.42f),
                        radius = min * (0.36f + progress * 0.17f),
                        center = Offset(w * 0.5f, h * 0.52f),
                        style = Stroke(width = min * 0.011f),
                    )
                }
            }

            // Sci-fi orbit arc accents.
            drawArc(
                color = Color(0xFF7DB8FF).copy(alpha = 0.55f),
                startAngle = -60f + (phase * 57.2958f) * 0.25f,
                sweepAngle = 86f,
                useCenter = false,
                topLeft = Offset(w * 0.09f, h * 0.09f),
                size = Size(w * 0.82f, h * 0.82f),
                style = Stroke(width = min * 0.009f, cap = StrokeCap.Round),
            )

            // --- Hair back ---
            val hairBack = Path().apply {
                moveTo(w * 0.50f, h * 0.13f)
                cubicTo(w * 0.30f, h * 0.13f, w * 0.235f, h * 0.32f, w * 0.245f, h * 0.56f)
                cubicTo(w * 0.25f, h * 0.68f, w * 0.22f, h * 0.76f, w * 0.27f, h * 0.82f)
                cubicTo(w * 0.36f, h * 0.86f, w * 0.40f, h * 0.80f, w * 0.42f, h * 0.72f)
                lineTo(w * 0.58f, h * 0.72f)
                cubicTo(w * 0.60f, h * 0.80f, w * 0.64f, h * 0.86f, w * 0.73f, h * 0.82f)
                cubicTo(w * 0.78f, h * 0.76f, w * 0.75f, h * 0.68f, w * 0.755f, h * 0.56f)
                cubicTo(w * 0.765f, h * 0.32f, w * 0.70f, h * 0.13f, w * 0.50f, h * 0.13f)
                close()
            }
            drawPath(
                path = hairBack,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF1A2246), Color(0xFF111731), Color(0xFF0B1024)),
                    startY = h * 0.12f,
                    endY = h * 0.86f,
                ),
            )

            // --- Shoulders / futuristic jacket ---
            val jacket = Path().apply {
                moveTo(w * 0.16f, h * 1.02f)
                cubicTo(w * 0.18f, h * 0.86f, w * 0.30f, h * 0.79f, w * 0.42f, h * 0.76f)
                lineTo(w * 0.50f, h * 0.83f)
                lineTo(w * 0.58f, h * 0.76f)
                cubicTo(w * 0.70f, h * 0.79f, w * 0.82f, h * 0.86f, w * 0.84f, h * 1.02f)
                close()
            }
            drawPath(
                path = jacket,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF32488C), Color(0xFF22336B), Color(0xFF17234A)),
                    startY = h * 0.76f,
                    endY = h * 1.02f,
                ),
            )
            // Jacket lapel + inner top.
            val lapelLeft = Path().apply {
                moveTo(w * 0.42f, h * 0.76f)
                lineTo(w * 0.50f, h * 0.84f)
                lineTo(w * 0.455f, h * 0.98f)
                lineTo(w * 0.38f, h * 0.84f)
                close()
            }
            drawPath(lapelLeft, color = Color(0xFF4F6DC2).copy(alpha = 0.7f))
            val lapelRight = Path().apply {
                moveTo(w * 0.58f, h * 0.76f)
                lineTo(w * 0.50f, h * 0.84f)
                lineTo(w * 0.545f, h * 0.98f)
                lineTo(w * 0.62f, h * 0.84f)
                close()
            }
            drawPath(lapelRight, color = Color(0xFF4F6DC2).copy(alpha = 0.55f))
            // Inner tee at chest.
            val tee = Path().apply {
                moveTo(w * 0.44f, h * 0.80f)
                lineTo(w * 0.50f, h * 0.88f)
                lineTo(w * 0.56f, h * 0.80f)
                lineTo(w * 0.585f, h * 1.02f)
                lineTo(w * 0.415f, h * 1.02f)
                close()
            }
            drawPath(
                path = tee,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFF6FAFF), Color(0xFFC9DBFB)),
                    startY = h * 0.80f,
                    endY = h * 1.02f,
                ),
            )
            // Glowing circuit lines on jacket.
            drawLine(
                color = Color(0xFF7DB8FF).copy(alpha = 0.75f),
                start = Offset(w * 0.29f, h * 0.86f),
                end = Offset(w * 0.36f, h * 0.92f),
                strokeWidth = min * 0.008f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xFF7DB8FF).copy(alpha = 0.55f),
                start = Offset(w * 0.36f, h * 0.92f),
                end = Offset(w * 0.36f, h * 0.98f),
                strokeWidth = min * 0.008f,
                cap = StrokeCap.Round,
            )
            drawCircle(Color(0xFFBFE2FF), radius = min * 0.012f, center = Offset(w * 0.36f, h * 0.92f))
            // Amber "L" pin badge.
            drawCircle(Color(0xFFFFC56B), radius = min * 0.022f, center = Offset(w * 0.645f, h * 0.875f))
            drawCircle(Color(0xFF1B2559), radius = min * 0.011f, center = Offset(w * 0.645f, h * 0.875f))

            // --- Neck ---
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFF8CDB4), Color(0xFFEAB096)),
                    startY = h * 0.62f,
                    endY = h * 0.82f,
                ),
                topLeft = Offset(w * 0.455f, h * 0.64f),
                size = Size(w * 0.09f, h * 0.17f),
                cornerRadius = CornerRadius(min * 0.03f, min * 0.03f),
            )

            // --- Ears ---
            drawCircle(Color(0xFFF4C3A9), radius = min * 0.026f, center = Offset(w * 0.335f, h * 0.445f))
            drawCircle(Color(0xFFF4C3A9), radius = min * 0.026f, center = Offset(w * 0.665f, h * 0.445f))

            // --- Face ---
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFEBDD), Color(0xFFF8CDB4), Color(0xFFEDB398)),
                    center = Offset(w * 0.46f, h * 0.38f),
                    radius = min * 0.24f,
                ),
                topLeft = Offset(w * 0.35f, h * 0.215f),
                size = Size(w * 0.30f, h * 0.40f),
            )

            // Cheek blush.
            drawCircle(Color(0xFFFF8FA8).copy(alpha = 0.22f), radius = min * 0.04f, center = Offset(w * 0.39f, h * 0.505f))
            drawCircle(Color(0xFFFF8FA8).copy(alpha = 0.22f), radius = min * 0.04f, center = Offset(w * 0.61f, h * 0.505f))

            // --- Eyes ---
            val eyeOpenNow = eyeOpen.coerceIn(0.06f, 1f)
            val eyeY = h * 0.415f
            val eyeRadius = min * 0.0195f
            listOf(w * 0.435f, w * 0.565f).forEachIndexed { index, ex ->
                // Sclera.
                drawOval(
                    color = Color.White.copy(alpha = 0.96f),
                    topLeft = Offset(ex - eyeRadius * 1.35f, eyeY - eyeRadius * 0.72f * eyeOpenNow),
                    size = Size(eyeRadius * 2.7f, eyeRadius * 1.44f * eyeOpenNow),
                )
                // Iris.
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF8FC2FF), Color(0xFF3D8BFF), Color(0xFF1B3F8F)),
                        center = Offset(ex, eyeY),
                        radius = eyeRadius * 0.95f,
                    ),
                    radius = eyeRadius * 0.72f * eyeOpenNow.coerceAtLeast(0.35f),
                    center = Offset(ex, eyeY),
                )
                // Pupil + catchlight.
                drawCircle(
                    color = Color(0xFF0D1B36),
                    radius = eyeRadius * 0.32f * eyeOpenNow.coerceAtLeast(0.35f),
                    center = Offset(ex, eyeY),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.92f),
                    radius = eyeRadius * 0.17f,
                    center = Offset(ex - eyeRadius * 0.26f, eyeY - eyeRadius * 0.22f),
                )
                // Eyeliner / lashes.
                drawArc(
                    color = Color(0xFF1B2559),
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(ex - eyeRadius * 1.38f, eyeY - eyeRadius * 0.86f * eyeOpenNow.coerceAtLeast(0.06f)),
                    size = Size(eyeRadius * 2.76f, eyeRadius * 1.7f * eyeOpenNow.coerceAtLeast(0.06f)),
                    style = Stroke(width = min * 0.008f, cap = StrokeCap.Round),
                )
                // Eyebrow.
                drawArc(
                    color = Color(0xFF1A2246),
                    startAngle = 205f,
                    sweepAngle = 122f,
                    useCenter = false,
                    topLeft = Offset(ex - eyeRadius * 1.65f, eyeY - eyeRadius * 2.7f - (if (index == 0) 0f else min * 0.002f)),
                    size = Size(eyeRadius * 3.3f, eyeRadius * 1.9f),
                    style = Stroke(width = min * 0.009f, cap = StrokeCap.Round),
                )
            }

            // --- Nose ---
            val nosePath = Path().apply {
                moveTo(w * 0.497f, h * 0.445f)
                quadraticBezierTo(w * 0.482f, h * 0.495f, w * 0.50f, h * 0.50f)
            }
            drawPath(
                path = nosePath,
                color = Color(0xFFD6957F).copy(alpha = 0.8f),
                style = Stroke(width = min * 0.007f, cap = StrokeCap.Round),
            )

            // --- Lips (lip-synced when speaking) ---
            val mouthCx = w * 0.5f
            val mouthCy = h * 0.56f
            if (mouthOpen > 0.08f) {
                // Open mouth.
                drawOval(
                    color = Color(0xFF5E1F31),
                    topLeft = Offset(mouthCx - w * 0.047f, mouthCy - h * 0.006f),
                    size = Size(w * 0.094f, h * 0.016f + mouthOpen * h * 0.042f),
                )
                // Upper lip.
                drawOval(
                    color = Color(0xFFE4687A),
                    topLeft = Offset(mouthCx - w * 0.052f, mouthCy - h * 0.012f),
                    size = Size(w * 0.104f, h * 0.017f),
                )
                // Lower lip.
                drawOval(
                    color = Color(0xFFF18C9C),
                    topLeft = Offset(mouthCx - w * 0.042f, mouthCy + h * 0.008f + mouthOpen * h * 0.026f),
                    size = Size(w * 0.084f, h * 0.018f),
                )
            } else {
                // Soft closed smile.
                val upper = Path().apply {
                    moveTo(mouthCx - w * 0.052f, mouthCy)
                    quadraticBezierTo(mouthCx - w * 0.02f, mouthCy - h * 0.016f, mouthCx, mouthCy - h * 0.006f)
                    quadraticBezierTo(mouthCx + w * 0.02f, mouthCy - h * 0.016f, mouthCx + w * 0.052f, mouthCy)
                    quadraticBezierTo(mouthCx, mouthCy + h * 0.012f, mouthCx - w * 0.052f, mouthCy)
                    close()
                }
                drawPath(upper, color = Color(0xFFE4687A))
                val lower = Path().apply {
                    moveTo(mouthCx - w * 0.044f, mouthCy + h * 0.002f)
                    quadraticBezierTo(mouthCx, mouthCy + h * 0.026f, mouthCx + w * 0.044f, mouthCy + h * 0.002f)
                    quadraticBezierTo(mouthCx, mouthCy + h * 0.010f, mouthCx - w * 0.044f, mouthCy + h * 0.002f)
                    close()
                }
                drawPath(lower, color = Color(0xFFF18C9C))
            }

            // --- Hair front (fringe + side locks) ---
            val fringe = Path().apply {
                moveTo(w * 0.325f, h * 0.40f)
                cubicTo(w * 0.315f, h * 0.22f, w * 0.42f, h * 0.155f, w * 0.50f, h * 0.155f)
                cubicTo(w * 0.60f, h * 0.155f, w * 0.69f, h * 0.23f, w * 0.675f, h * 0.40f)
                cubicTo(w * 0.655f, h * 0.30f, w * 0.60f, h * 0.255f, w * 0.535f, h * 0.255f)
                cubicTo(w * 0.47f, h * 0.255f, w * 0.44f, h * 0.30f, w * 0.40f, h * 0.335f)
                cubicTo(w * 0.365f, h * 0.365f, w * 0.345f, h * 0.37f, w * 0.325f, h * 0.40f)
                close()
            }
            drawPath(
                path = fringe,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF232C57), Color(0xFF0F1530)),
                    startY = h * 0.15f,
                    endY = h * 0.42f,
                ),
            )
            // Side locks.
            val leftLock = Path().apply {
                moveTo(w * 0.335f, h * 0.36f)
                cubicTo(w * 0.30f, h * 0.46f, w * 0.295f, h * 0.60f, w * 0.315f, h * 0.72f)
                cubicTo(w * 0.35f, h * 0.66f, w * 0.36f, h * 0.55f, w * 0.362f, h * 0.44f)
                close()
            }
            drawPath(leftLock, color = Color(0xFF131A3A))
            val rightLock = Path().apply {
                moveTo(w * 0.665f, h * 0.36f)
                cubicTo(w * 0.70f, h * 0.46f, w * 0.705f, h * 0.60f, w * 0.685f, h * 0.72f)
                cubicTo(w * 0.65f, h * 0.66f, w * 0.64f, h * 0.55f, w * 0.638f, h * 0.44f)
                close()
            }
            drawPath(rightLock, color = Color(0xFF131A3A))
            // Futuristic hair highlight.
            val highlight = Path().apply {
                moveTo(w * 0.42f, h * 0.205f)
                cubicTo(w * 0.52f, h * 0.17f, w * 0.60f, h * 0.20f, w * 0.635f, h * 0.285f)
            }
            drawPath(
                path = highlight,
                color = Color(0xFF7DB8FF).copy(alpha = 0.45f),
                style = Stroke(width = min * 0.011f, cap = StrokeCap.Round),
            )

            // --- Ear cuff (neural link) ---
            drawArc(
                color = Color(0xFF7DB8FF).copy(alpha = 0.95f),
                startAngle = -70f,
                sweepAngle = 190f,
                useCenter = false,
                topLeft = Offset(w * 0.655f, h * 0.405f),
                size = Size(w * 0.055f, h * 0.075f),
                style = Stroke(width = min * 0.011f, cap = StrokeCap.Round),
            )
            val pulse = 0.55f + 0.45f * abs(sin(phase * 2f))
            drawCircle(
                color = Color(0xFFFFC56B).copy(alpha = pulse),
                radius = min * 0.016f,
                center = Offset(w * 0.705f, h * 0.395f),
            )
            drawCircle(
                color = Color(0xFFFFE2A8).copy(alpha = 0.35f * pulse),
                radius = min * 0.05f,
                center = Offset(w * 0.705f, h * 0.395f),
            )

            // --- Subtle hand / wave gesture ---
            val wrist = Offset(w * 0.675f, h * (0.83f - 0.12f * raise))
            val palmCenter = Offset(w * 0.735f, h * (0.80f - 0.22f * raise))
            // Sleeve.
            drawLine(
                brush = Brush.linearGradient(
                    listOf(Color(0xFF32488C), Color(0xFF22336B)),
                    start = Offset(w * 0.60f, h * 0.91f),
                    end = wrist,
                ),
                start = Offset(w * 0.60f, h * 0.91f),
                end = wrist,
                strokeWidth = min * 0.085f,
                cap = StrokeCap.Round,
            )
            rotate(degrees = waveAngle, pivot = wrist) {
                // Palm.
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFFFFE2D0), Color(0xFFF3BE9F)),
                        start = Offset(palmCenter.x - min * 0.04f, palmCenter.y),
                        end = Offset(palmCenter.x + min * 0.04f, palmCenter.y + min * 0.09f),
                    ),
                    topLeft = Offset(palmCenter.x - min * 0.042f, palmCenter.y - min * 0.04f),
                    size = Size(min * 0.084f, min * 0.095f),
                    cornerRadius = CornerRadius(min * 0.036f, min * 0.036f),
                )
                // Fingers (4 capsules + thumb).
                val fingerSpread = listOf(-0.030f, -0.010f, 0.010f, 0.030f)
                fingerSpread.forEachIndexed { index, dx ->
                    val baseX = palmCenter.x + min * dx
                    val baseY = palmCenter.y - min * 0.024f
                    val length = min * (0.075f - if (index == 1 || index == 2) 0f else 0.012f)
                    drawLine(
                        color = if (index == 0) Color(0xFFF8CDB4) else Color(0xFFFFE2D0),
                        start = Offset(baseX, baseY),
                        end = Offset(baseX + min * dx * 0.55f, baseY - length),
                        strokeWidth = min * 0.024f,
                        cap = StrokeCap.Round,
                    )
                }
                // Thumb.
                drawLine(
                    color = Color(0xFFF8CDB4),
                    start = Offset(palmCenter.x - min * 0.036f, palmCenter.y + min * 0.01f),
                    end = Offset(palmCenter.x - min * 0.068f, palmCenter.y - min * 0.02f),
                    strokeWidth = min * 0.026f,
                    cap = StrokeCap.Round,
                )
                // Glowing wrist band.
                drawLine(
                    color = Color(0xFF7DB8FF).copy(alpha = 0.85f),
                    start = Offset(wrist.x - min * 0.038f, wrist.y + min * 0.005f),
                    end = Offset(wrist.x + min * 0.038f, wrist.y + min * 0.005f),
                    strokeWidth = min * 0.014f,
                    cap = StrokeCap.Round,
                )
            }

            // --- Speaking wave pulse ---
            val waveCount = 7
            val waveWidth = min * 0.016f
            val waveGap = min * 0.034f
            val startX = w * 0.5f - (waveCount - 1) * waveGap * 0.5f
            val baseY = h * 0.945f
            repeat(waveCount) { index ->
                val energy = when {
                    speaking -> 0.25f + 0.75f * abs(sin(phase * 3.2f + index * 0.9f))
                    listening -> 0.18f + 0.16f * abs(sin(phase * 2f + index * 0.6f))
                    else -> 0.14f + 0.10f * abs(sin(phase * 1.4f + index * 0.4f))
                }
                val barHeight = min * 0.012f + min * 0.075f * energy
                val color = when {
                    speaking -> if (index % 2 == 0) Color(0xFF3D8BFF) else Color(0xFFFFB25C)
                    listening -> Color(0xFF5AA6FF)
                    else -> Color(0xFF7DB8FF).copy(alpha = 0.65f)
                }
                drawLine(
                    color = color,
                    start = Offset(startX + index * waveGap, baseY),
                    end = Offset(startX + index * waveGap, baseY - barHeight),
                    strokeWidth = waveWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

/**
 * Neural orb / particle fallback avatar: dark core, golden constellation cluster,
 * orbit rings and warm aura. Mirrors the orb mode visible in the reference home.
 */
@Composable
fun LisaNeuralOrbAvatar(
    motionState: LisaMotionState,
    modifier: Modifier = Modifier,
    orbSize: Dp = 186.dp,
    onTap: (() -> Unit)? = null,
) {
    val mode = motionState.mode
    val speaking = mode == LisaMotionMode.SPEAKING || mode == LisaMotionMode.DANCE
    val listening = mode == LisaMotionMode.LISTENING
    val infinite = rememberInfiniteTransition(label = "lisa_orb")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    LisaMotionMode.DANCE -> 1400
                    LisaMotionMode.SPEAKING -> 2400
                    else -> 5200
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_orb_spin",
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lisa_orb_breathe",
    )

    Box(
        modifier = modifier
            .size(orbSize)
            .graphicsLayer {
                scaleX = if (speaking) breathe else 1f
                scaleY = if (speaking) breathe else 1f
            }
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val min = size.minDimension
            val c = center

            // Warm aura + listening rings.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFC46B).copy(alpha = 0.42f),
                        Color(0xFFFFD79A).copy(alpha = 0.18f),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = min * 0.68f,
                ),
                radius = min * 0.68f,
                center = c,
            )
            if (listening) {
                repeat(3) { ring ->
                    val progress = ((spin / (2f * PI).toFloat()) + ring / 3f) % 1f
                    drawCircle(
                        color = LisaPalette.Blue.copy(alpha = (1f - progress) * 0.45f),
                        radius = min * (0.38f + progress * 0.14f),
                        center = c,
                        style = Stroke(width = min * 0.012f),
                    )
                }
            }

            // Dark core disc.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1B1508), Color(0xFF0B0B10), Color(0xFF04060B)),
                    center = c,
                    radius = min * 0.40f,
                ),
                radius = min * 0.37f,
                center = c,
            )
            // Golden rim.
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFFF5B301),
                        Color(0xFFFFD77A),
                        Color(0xFFE08A1E),
                        Color(0xFFFFE2A0),
                        Color(0xFFF5B301),
                    ),
                    center = c,
                ),
                radius = min * 0.37f,
                center = c,
                style = Stroke(width = min * 0.034f),
            )

            // Neural constellation inside the orb.
            val nodeCount = 40
            val clusterRadius = min * 0.27f
            val golden = 2.39996323f
            val nodes = List(nodeCount) { i ->
                val radius = clusterRadius * kotlin.math.sqrt((i + 0.6f) / nodeCount)
                val angle = i * golden + spin * (if (i % 2 == 0) 0.55f else -0.35f)
                val wobble = 1f + 0.10f * sin(spin * 2f + i)
                Offset(
                    c.x + cos(angle) * radius * wobble,
                    c.y + sin(angle) * radius * wobble * 0.86f,
                )
            }
            for (i in nodes.indices) {
                for (step in 1..2) {
                    val j = (i + step * 7) % nodeCount
                    if (i == j) continue
                    val a = nodes[i]
                    val b = nodes[j]
                    val dist = hypot(b.x - a.x, b.y - a.y)
                    if (dist < clusterRadius * 0.52f) {
                        drawLine(
                            color = Color(0xFFFFC56B).copy(alpha = 0.42f),
                            start = a,
                            end = b,
                            strokeWidth = min * 0.006f,
                        )
                    }
                }
            }
            nodes.forEachIndexed { index, point ->
                val warmNode = index % 5 != 0
                drawCircle(
                    color = if (warmNode) Color(0xFFFFD277) else Color(0xFF8FC2FF),
                    radius = min * (if (index % 4 == 0) 0.017f else 0.011f),
                    center = point,
                    alpha = 0.95f,
                )
            }
            // Orbiting rings.
            listOf(-24f, 26f, 78f).forEachIndexed { index, angle ->
                rotate(degrees = angle + (if (index == 1) -spin * 10f else spin * 6f), pivot = c) {
                    drawOval(
                        color = Color(0xFFFFD277).copy(alpha = 0.30f),
                        topLeft = Offset(c.x - min * 0.29f, c.y - min * 0.10f),
                        size = Size(min * 0.58f, min * 0.20f),
                        style = Stroke(width = min * 0.008f),
                    )
                }
            }
            // Bright center.
            drawCircle(
                color = Color(0xFFFFF3D1).copy(alpha = 0.9f),
                radius = min * 0.028f * (if (speaking) 1.15f else 1f),
                center = c,
            )
            drawCircle(
                color = Color(0xFFFFC56B).copy(alpha = 0.35f),
                radius = min * 0.085f,
                center = c,
            )
        }
    }
}

/** Center-stage wrapper: warm glow + lanterns + avatar/orb toggle. */
@Composable
fun LisaAvatarStage(
    motionState: LisaMotionState,
    orbMode: Boolean,
    onToggleMode: () -> Unit,
    onTapAvatar: () -> Unit,
    modifier: Modifier = Modifier,
    lipSyncSource: LisaLipSyncSource = LisaLipSyncSource(),
    emotion: LisaAvatarEmotionState = LisaAvatarEmotionState(),
) {
    // Optional wallpaper-companion look with neon edges, toggled inside the stage.
    var wallpaperStyle by rememberSaveable { mutableStateOf(false) }
    val accent = when (emotion.expression) {
        com.lisa.ai.avatar.LisaAvatarExpression.SAD -> Color(0xFF7FA8FF)
        com.lisa.ai.avatar.LisaAvatarExpression.BANTER -> Color(0xFFFF7AB8)
        com.lisa.ai.avatar.LisaAvatarExpression.LAUGH,
        com.lisa.ai.avatar.LisaAvatarExpression.HAPPY -> Color(0xFFFFC857)
        com.lisa.ai.avatar.LisaAvatarExpression.EXPLAINING -> Color(0xFF58E0D0)
        com.lisa.ai.avatar.LisaAvatarExpression.SURPRISED -> Color(0xFFB388FF)
        else -> Color(0xFF7DB8FF)
    }
    val active = motionState.mode != LisaMotionMode.IDLE || lipSyncSource.isSpeaking
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(286.dp)
            .clip(RoundedCornerShape(if (wallpaperStyle) 24.dp else 0.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (wallpaperStyle) {
            // Wallpaper-companion backdrop: deep night gradient + emotion-tinted neon edges.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0B1024), Color(0xFF141C3E), Color(0xFF22143A)),
                        ),
                    ),
            )
            Canvas(modifier = Modifier.matchParentSize()) {
                val edge = 5.dp.toPx()
                drawRoundRect(
                    brush = Brush.sweepGradient(
                        listOf(
                            accent.copy(alpha = 0.95f),
                            Color(0xFF7B5CFF).copy(alpha = 0.85f),
                            Color(0xFF35D6E8).copy(alpha = 0.90f),
                            accent.copy(alpha = 0.95f),
                        ),
                    ),
                    topLeft = Offset(edge / 2f, edge / 2f),
                    size = Size(size.width - edge, size.height - edge),
                    cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
                    style = Stroke(width = edge),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (active) 0.42f else 0.28f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.52f),
                        radius = size.width * 0.50f,
                    ),
                    radius = size.width * 0.50f,
                    center = Offset(size.width * 0.5f, size.height * 0.52f),
                )
                // Subtle floating neon particles for the wallpaper vibe.
                repeat(10) { i ->
                    val fx = ((i * 0.137f + (if (active) 0.04f else 0f)) % 1f) * size.width
                    val fy = ((i * 0.291f + 0.08f) % 1f) * size.height
                    drawCircle(
                        color = accent.copy(alpha = 0.35f),
                        radius = (1.6f + (i % 3)) * density,
                        center = Offset(fx, fy),
                    )
                }
            }
        } else {
            // Warm ambient glow behind the character / orb.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFFE1AE).copy(alpha = 0.65f),
                            Color(0xFFFFF2DD).copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.width * 0.56f,
                    ),
                    radius = size.width * 0.56f,
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                )
            }
            LisaLanternField(
                modifier = Modifier.fillMaxSize(),
                lanternCount = 8,
                seed = 9,
            )
        }
        if (orbMode) {
            LisaNeuralOrbAvatar(
                motionState = motionState,
                modifier = Modifier.size(190.dp),
                onTap = onTapAvatar,
            )
        } else {
            LisaLivingAvatar(
                motionState = motionState,
                lipSyncSource = lipSyncSource,
                emotion = emotion,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(286.dp),
                onTap = onTapAvatar,
            )
            // Live emotion chip so the user can see what the emotion engine is feeling.
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (wallpaperStyle) Color(0xFF0B1024).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.86f),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (wallpaperStyle) accent else LisaPalette.Pink),
                    )
                    Text(
                        text = " ${emotion.label}",
                        color = if (wallpaperStyle) Color(0xFFEAF1FF) else LisaPalette.InkSoft,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        // Wallpaper / neon-edge style toggle.
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (wallpaperStyle) Color(0xFF0B1024).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.88f),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 10.dp, top = 8.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable { wallpaperStyle = !wallpaperStyle },
        ) {
            Text(
                text = if (wallpaperStyle) "🖼️ Classic" else "✨ Wallpaper",
                color = if (wallpaperStyle) Color(0xFFEAF1FF) else LisaPalette.Ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (wallpaperStyle) Color(0xFF0B1024).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.88f),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onToggleMode),
        ) {
            Text(
                text = if (orbMode) "✨ Lisa" else "🌌 Orb",
                color = if (wallpaperStyle) Color(0xFFEAF1FF) else LisaPalette.Ink,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}
