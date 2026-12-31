package com.lisa.ai.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionState
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun LisaMotionAvatar(
    motionState: LisaMotionState,
    onTapAvatar: () -> Unit,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 196.dp
) {
    val infinite = rememberInfiniteTransition(label = "lisa_motion")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (motionState.mode == LisaMotionMode.DANCE) 650 else 1500,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "lisa_phase"
    )

    val swayOffset = when (motionState.mode) {
        LisaMotionMode.DANCE -> sin(phase) * 26f
        LisaMotionMode.SPEAKING -> sin(phase) * 8f
        LisaMotionMode.LISTENING -> sin(phase) * 4f
        else -> sin(phase) * 3f
    }
    val bounceY = when (motionState.mode) {
        LisaMotionMode.DANCE -> -abs(sin(phase)) * 22f
        LisaMotionMode.NOD -> sin(phase * 2f) * 10f
        LisaMotionMode.SPEAKING -> sin(phase * 2f) * 5f
        else -> 0f
    }
    val targetYaw = when (motionState.mode) {
        LisaMotionMode.DANCE -> sin(phase) * 24f
        else -> motionState.yawDegrees
    }
    val animatedYaw by animateFloatAsState(
        targetValue = targetYaw,
        animationSpec = tween(260),
        label = "lisa_yaw"
    )
    val scalePulse by animateFloatAsState(
        targetValue = when (motionState.mode) {
            LisaMotionMode.DANCE -> 1.08f
            LisaMotionMode.SPEAKING -> 1.05f
            LisaMotionMode.LISTENING -> 1.03f
            else -> 1f
        },
        animationSpec = tween(220),
        label = "lisa_scale"
    )
    val energy = when (motionState.mode) {
        LisaMotionMode.DANCE -> 1f
        LisaMotionMode.SPEAKING -> 0.8f
        LisaMotionMode.LISTENING -> 0.65f
        else -> motionState.energy.coerceIn(0.15f, 0.5f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(avatarSize)
            .graphicsLayer {
                translationX = swayOffset
                translationY = bounceY
                rotationY = animatedYaw
                scaleX = scalePulse
                scaleY = scalePulse
                cameraDistance = 12f * density
            }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFFF2F9FF), Color(0xFFB7DCFF), Color(0xFF6BA6E8))
                )
            )
            .clickable(onClick = onTapAvatar)
    ) {
        Canvas(modifier = Modifier.size(avatarSize)) {
            val minDim = size.minDimension
            // Soft reactive halo rings behind the face.
            val pulse = abs(sin(phase))
            drawCircle(
                color = Color.White.copy(alpha = 0.18f + 0.16f * energy),
                radius = minDim * (0.44f + 0.04f * pulse),
                style = Stroke(width = minDim * 0.018f)
            )
            drawCircle(
                color = Color(0xFF6BA6E8).copy(alpha = 0.28f + 0.22f * energy),
                radius = minDim * (0.36f + 0.03f * sin(phase * 2f)),
                style = Stroke(width = minDim * 0.012f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = minDim * 0.42f,
                style = Stroke(width = minDim * 0.02f)
            )

            // Expressive eyes + mouth indicator.
            val eyeY = size.height * 0.43f
            val eyeRadius = minDim * 0.038f
            val blink = if (motionState.mode == LisaMotionMode.IDLE && sin(phase) > 0.96f) 0.35f else 1f
            drawCircle(
                Color(0xFF15263B),
                radius = eyeRadius * blink,
                center = Offset(size.width * 0.38f, eyeY),
                alpha = 0.92f
            )
            drawCircle(
                Color(0xFF15263B),
                radius = eyeRadius * blink,
                center = Offset(size.width * 0.62f, eyeY),
                alpha = 0.92f
            )
            drawCircle(
                Color.White.copy(alpha = 0.85f),
                radius = eyeRadius * 0.32f,
                center = Offset(size.width * 0.392f, eyeY - eyeRadius * 0.32f)
            )
            drawCircle(
                Color.White.copy(alpha = 0.85f),
                radius = eyeRadius * 0.32f,
                center = Offset(size.width * 0.632f, eyeY - eyeRadius * 0.32f)
            )

            val mouthOpen = when (motionState.mode) {
                LisaMotionMode.SPEAKING, LisaMotionMode.DANCE ->
                    minDim * (0.055f + 0.045f * abs(sin(phase * 2f)))
                LisaMotionMode.LISTENING -> minDim * 0.03f
                else -> minDim * 0.018f
            }
            drawLine(
                color = Color(0xFF15263B),
                start = Offset(size.width * 0.42f, size.height * 0.64f),
                end = Offset(size.width * 0.58f, size.height * 0.64f),
                strokeWidth = mouthOpen.coerceIn(4f, minDim * 0.05f),
                cap = StrokeCap.Round
            )
            // Small cheek glows while speaking/listening.
            if (energy > 0.5f) {
                drawCircle(
                    Color(0xFFFF8FB1).copy(alpha = 0.28f * energy),
                    radius = minDim * 0.045f,
                    center = Offset(size.width * 0.28f, size.height * 0.58f)
                )
                drawCircle(
                    Color(0xFFFF8FB1).copy(alpha = 0.28f * energy),
                    radius = minDim * 0.045f,
                    center = Offset(size.width * 0.72f, size.height * 0.58f)
                )
            }
        }
        Text(
            text = "LISA",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF0E2238),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
        )
    }
}
