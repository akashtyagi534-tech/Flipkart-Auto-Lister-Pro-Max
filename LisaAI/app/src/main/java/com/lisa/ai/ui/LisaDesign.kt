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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Shared Lisa AI palette — airy light home + deep-space onboarding. */
object LisaPalette {
    val Ink = Color(0xFF1B2559)
    val InkSoft = Color(0xFF5F6C97)
    val InkFaint = Color(0xFF98A5C8)
    val Blue = Color(0xFF3D8BFF)
    val BlueDeep = Color(0xFF2563EB)
    val Sky = Color(0xFF7DB8FF)
    val BgTop = Color(0xFFE4EEFF)
    val BgMid = Color(0xFFF0F6FF)
    val BgBottom = Color(0xFFF8FBFF)
    val Card = Color(0xFFFFFFFF)
    val CardTint = Color(0xFFE7F0FF)
    val Line = Color(0xFFC9DBFA)
    val Amber = Color(0xFFFFB25C)
    val Gold = Color(0xFFF5B301)
    val Warm = Color(0xFFFF9A4D)
    val Pink = Color(0xFFFF5C7A)
    val Mint = Color(0xFF34D399)
    val DarkBg = Color(0xFF060D1C)
    val DarkBg2 = Color(0xFF0A1830)
    val DarkPanel = Color(0xFF0E1E35)
    val DarkLine = Color(0xFF2A4568)
    val DarkMuted = Color(0xFF8CA3C2)
    val DarkText = Color(0xFFEAF3FF)
}

/** Twinkling deep-space starfield used by the splash / onboarding screens. */
@Composable
fun LisaStarfield(
    modifier: Modifier = Modifier,
    starCount: Int = 110,
    seed: Int = 7,
    showBottomGlow: Boolean = true,
    accent: Color = Color(0xFF2F7BFF),
) {
    val infinite = rememberInfiniteTransition(label = "lisa_starfield")
    val twinkle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lisa_twinkle",
    )
    val stars = remember(starCount, seed) {
        val rnd = Random(seed)
        List(starCount) {
            Triple(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat() * 1.7f)
        }
    }
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(LisaPalette.DarkBg, Color(0xFF071324), LisaPalette.DarkBg2),
            ),
        )
        if (showBottomGlow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 1.02f),
                    radius = size.width * 0.95f,
                ),
                radius = size.width * 0.95f,
                center = Offset(size.width * 0.5f, size.height * 1.02f),
            )
        }
        stars.forEachIndexed { index, (fx, fy, radius) ->
            val wave = (sin((twinkle * 2f * PI + index * 1.7).toFloat()) * 0.5f + 0.5f)
            val alpha = (0.22f + 0.58f * wave).coerceIn(0f, 1f)
            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = radius * density * 0.68f,
                center = Offset(fx * size.width, fy * size.height),
            )
        }
    }
}

/** Glowing blue neural core (Lisa's "roshni") with soft pulse and orbit sparks. */
@Composable
fun LisaNeuralCore(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    energy: Float = 0.6f,
    coreColor: Color = Color(0xFF4DA6FF),
) {
    val infinite = rememberInfiniteTransition(label = "lisa_core_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lisa_core_pulse_value",
    )
    val orbit by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_core_orbit",
    )
    Canvas(modifier = modifier.size(size)) {
        val c = center
        val r = this.size.minDimension * 0.5f
        val e = energy.coerceIn(0f, 1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = 0.55f),
                    coreColor.copy(alpha = 0.18f + 0.08f * e),
                    Color.Transparent,
                ),
                center = c,
                radius = r * 1.62f,
            ),
            radius = r * 1.62f,
            center = c,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White,
                    Color(0xFFCBE8FF),
                    coreColor,
                    Color(0xFF1450B8),
                    Color(0xFF0A2360),
                ),
                center = c,
                radius = r * 0.7f,
            ),
            radius = r * 0.62f * pulse,
            center = c,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.96f),
            radius = r * 0.2f * pulse,
            center = c,
        )
        // Small orbiting sparks.
        repeat(7) { i ->
            val angle = orbit + i * (2f * PI / 7f).toFloat()
            val orbitRadius = r * (0.72f + 0.08f * (i % 2))
            val dotRadius = r * (if (i % 3 == 0) 0.045f else 0.03f)
            drawCircle(
                color = if (i % 3 == 0) Color(0xFFFFC56B) else Color.White.copy(alpha = 0.85f),
                radius = dotRadius,
                center = Offset(
                    c.x + cos(angle) * orbitRadius,
                    c.y + sin(angle) * orbitRadius,
                ),
            )
        }
    }
}

/** Warm floating paper lanterns + ambient glow for the post-open home stage. */
@Composable
fun LisaLanternField(
    modifier: Modifier = Modifier,
    lanternCount: Int = 9,
    seed: Int = 21,
) {
    val infinite = rememberInfiniteTransition(label = "lisa_lanterns")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_lantern_drift",
    )
    data class LanternSpec(val x: Float, val y: Float, val phase: Float, val scale: Float, val depth: Float)
    val lanterns = remember(lanternCount, seed) {
        val rnd = Random(seed)
        List(lanternCount) {
            LanternSpec(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                phase = rnd.nextFloat(),
                scale = 0.65f + rnd.nextFloat() * 0.75f,
                depth = 0.55f + rnd.nextFloat() * 0.45f,
            )
        }
    }
    Canvas(modifier = modifier) {
        lanterns.forEachIndexed { index, lantern ->
            val span = size.height * 1.16f
            val y = ((lantern.y + drift * lantern.depth + lantern.phase * 0.2f) % 1.12f) * span - size.height * 0.08f
            val sway = sin((drift * 6f * PI + index * 1.3f).toFloat()) * 7f * density
            val x = lantern.x * size.width + sway
            val s = lantern.scale * density * 7.2f
            val c = Offset(x, y)
            // Soft warm glow.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x88FFB066),
                        Color(0x33FF9A4D),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = s * 3.2f,
                ),
                radius = s * 3.2f,
                center = c,
            )
            // Lantern body.
            val bodyTopLeft = Offset(x - s * 0.46f, y - s * 0.78f)
            val bodySize = Size(s * 0.92f, s * 1.56f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFE7C2), Color(0xFFFFA95C), Color(0xFFEF7A3A)),
                    startY = bodyTopLeft.y,
                    endY = bodyTopLeft.y + bodySize.height,
                ),
                topLeft = bodyTopLeft,
                size = bodySize,
                cornerRadius = CornerRadius(s * 0.34f, s * 0.34f),
            )
            // Top cap + bottom rim.
            drawLine(
                color = Color(0xFFFFEDD2).copy(alpha = 0.9f),
                start = Offset(x - s * 0.34f, y - s * 0.84f),
                end = Offset(x + s * 0.34f, y - s * 0.84f),
                strokeWidth = s * 0.16f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xFFD9662F).copy(alpha = 0.8f),
                start = Offset(x - s * 0.30f, y + s * 0.82f),
                end = Offset(x + s * 0.30f, y + s * 0.82f),
                strokeWidth = s * 0.13f,
                cap = StrokeCap.Round,
            )
            // Flame core.
            drawCircle(
                color = Color(0xFFFFF8E1).copy(alpha = 0.92f),
                radius = s * 0.15f,
                center = Offset(x, y + s * 0.1f),
            )
        }
    }
}

/** Primary pill CTA — dark variant for onboarding, blue gradient for light screens. */
@Composable
fun LisaPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dark: Boolean = false,
    height: Dp = 54.dp,
) {
    val shape = RoundedCornerShape(28.dp)
    val bgBrush = when {
        !enabled && dark -> Brush.horizontalGradient(listOf(Color(0xFF16263D), Color(0xFF122036)))
        !enabled -> Brush.horizontalGradient(listOf(Color(0xFFCBD8F2), Color(0xFFC2D2F0)))
        dark -> Brush.horizontalGradient(listOf(Color(0xFF11407C), Color(0xFF0A2A56)))
        else -> Brush.horizontalGradient(listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)))
    }
    val borderColor = when {
        !enabled -> Color(0xFF2A3B52)
        dark -> Color(0xFF4DA6FF).copy(alpha = 0.85f)
        else -> Color(0xFF8CC2FF).copy(alpha = 0.9f)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(bgBrush)
            .then(
                if (enabled && !dark) {
                    Modifier.border(1.dp, borderColor, shape)
                } else {
                    Modifier.border(1.dp, borderColor, shape)
                },
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = when {
                !enabled && dark -> Color(0xFF6C7F99)
                !enabled -> Color(0xFFF4F8FF).copy(alpha = 0.75f)
                else -> Color.White
            },
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            letterSpacing = 0.4.sp,
        )
    }
}

/** Dark onboarding outline button ("Free key lo", "Paste karo", "Aage badho"). */
@Composable
fun LisaDarkOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(Color(0x3312243D).copy(alpha = 0.35f))
            .border(1.dp, Color(0xFF2C4668), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) LisaPalette.DarkText.copy(alpha = 0.95f) else LisaPalette.DarkMuted.copy(alpha = 0.5f),
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            letterSpacing = 0.3.sp,
        )
    }
}

/** Small circular step indicator dots shown at the bottom of the onboarding flow. */
@Composable
fun LisaStepDots(
    count: Int,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == activeIndex
            Box(
                modifier = Modifier
                    .size(if (active) 11.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (active) {
                            LisaPalette.Gold
                        } else {
                            Color(0xFF2E4767)
                        },
                    ),
            )
        }
    }
}

/** Frosted light card used across home / drawer / secondary screens. */
@Composable
fun LisaLightCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = Color.White.copy(alpha = 0.86f),
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    content: @Composable () -> Unit,
) {
    Surface(
        shape = shape,
        color = color,
        shadowElevation = 5.dp,
        tonalElevation = 0.dp,
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
    ) {
        content()
    }
}

/** Dark translucent glass card used on onboarding permission screens. */
@Composable
fun LisaDarkCard(
    modifier: Modifier = Modifier,
    borderColor: Color = Color(0xFF27445F),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xCC0C1D32))
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        content()
    }
}

/** Clip-safe glyph badge used by rows and cards. */
@Composable
fun LisaGlyphBadge(
    glyph: String,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    background: Color = Color(0xFFE9F1FF),
    glyphSize: Int = 18,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = glyph, fontSize = glyphSize.sp)
    }
}

@Composable
fun LisaSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
        color = LisaPalette.InkSoft,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.4.sp,
    )
}
