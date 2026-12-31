package com.lisa.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import com.lisa.ai.avatar.LisaAvatarEmotionEngine
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaAvatarExpression
import com.lisa.ai.avatar.LisaAvatarPose
import com.lisa.ai.avatar.LisaAvatarRig
import com.lisa.ai.avatar.LisaLipSyncEngine
import com.lisa.ai.avatar.LisaLipSyncFrame
import com.lisa.ai.avatar.LisaLipSyncSource
import com.lisa.ai.avatar.LisaPoint
import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionState
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

// Palette for the hand-painted 2.5D Lisa look: warm skin, long dark hair, gold jewellery,
// black choli and royal blue + gold lehenga.
private val AvSkin = Color(0xFFF3C4A4)
private val AvSkinLight = Color(0xFFFCE0CC)
private val AvSkinShadow = Color(0xFFD99A78)
private val AvSkinDeep = Color(0xFFB97A5B)
private val AvHairDark = Color(0xFF17111C)
private val AvHairMid = Color(0xFF2E1F2D)
private val AvHairLight = Color(0xFF563646)
private val AvBlue = Color(0xFF1E4FC2)
private val AvBlueDeep = Color(0xFF13347E)
private val AvBlueLight = Color(0xFF4C8DF6)
private val AvBlueSky = Color(0xFF8CB8FF)
private val AvBlouse = Color(0xFF14131C)
private val AvBlouseLight = Color(0xFF2A2738)
private val AvGold = Color(0xFFF2C14E)
private val AvGoldDeep = Color(0xFFC28B24)
private val AvGoldLight = Color(0xFFFFE8A8)
private val AvLip = Color(0xFFD95F72)
private val AvLipLight = Color(0xFFEE8393)
private val AvLipDark = Color(0xFF8E3145)

/**
 * Living 2.5D layered Lisa avatar.
 * Procedural Canvas rig: breathing, blinking, gaze, TTS viseme lips, facial expressions,
 * IK arms/hands, lehenga skirt sway, walking, turning / 360 yaw, sitting/standing and dance.
 */
@Composable
fun LisaLivingAvatar(
    motionState: LisaMotionState,
    lipSyncSource: LisaLipSyncSource,
    emotion: LisaAvatarEmotionState,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
) {
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var actionStartMs by remember { mutableLongStateOf(0L) }
    // Full frame rate while speaking/animating; ~30 fps for calm idle to save battery.
    val highFrameRate by rememberUpdatedState(
        motionState.mode != LisaMotionMode.IDLE ||
            motionState.danceEnabled ||
            lipSyncSource.isSpeaking,
    )

    LaunchedEffect(Unit) {
        val origin = withFrameNanos { it }
        var lastEmit = 0L
        while (isActive) {
            withFrameNanos { now ->
                val elapsed = (now - origin) / 1_000_000L
                val minInterval = if (highFrameRate) 16L else 33L
                if (elapsed == 0L || elapsed - lastEmit >= minInterval) {
                    lastEmit = elapsed
                    elapsedMs = elapsed
                }
            }
        }
    }
    LaunchedEffect(motionState.mode, motionState.actionNonce, motionState.seated) {
        actionStartMs = elapsedMs
    }

    val actionElapsedMs = (elapsedMs - actionStartMs).coerceAtLeast(0L)
    val lipElapsedMs = if (lipSyncSource.isSpeaking && lipSyncSource.startedAtNanos > 0L) {
        ((System.nanoTime() - lipSyncSource.startedAtNanos) / 1_000_000L).coerceAtLeast(0L)
    } else {
        0L
    }
    val lipSync = LisaLipSyncEngine.frameAt(lipSyncSource, lipElapsedMs)
    val pose = LisaAvatarRig.compute(
        mode = motionState.mode,
        seated = motionState.seated,
        elapsedMs = elapsedMs,
        actionElapsedMs = actionElapsedMs,
        energy = motionState.energy,
        emotion = emotion,
        lipSync = lipSync,
        yawDegrees = motionState.yawDegrees,
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
    ) {
        drawLivingAvatar(pose)
    }
}

private class VM(val ox: Float, val oy: Float, val s: Float, val scale: Float) {
    fun px(x: Float): Float = ox + (50f + (x - 50f) * scale) * s
    fun py(y: Float): Float = oy + (132f + (y - 132f) * scale) * s
    fun pt(x: Float, y: Float): Offset = Offset(px(x), py(y))
    fun len(v: Float): Float = v * s * scale
}

private fun Path.moveV(m: VM, x: Float, y: Float) {
    val p = m.pt(x, y)
    moveTo(p.x, p.y)
}

private fun Path.lineV(m: VM, x: Float, y: Float) {
    val p = m.pt(x, y)
    lineTo(p.x, p.y)
}

private fun Path.quadV(m: VM, cx: Float, cy: Float, x: Float, y: Float) {
    val c = m.pt(cx, cy)
    val p = m.pt(x, y)
    quadraticBezierTo(c.x, c.y, p.x, p.y)
}

private fun Path.cubicV(
    m: VM,
    c1x: Float,
    c1y: Float,
    c2x: Float,
    c2y: Float,
    x: Float,
    y: Float,
) {
    val c1 = m.pt(c1x, c1y)
    val c2 = m.pt(c2x, c2y)
    val p = m.pt(x, y)
    cubicTo(c1.x, c1.y, c2.x, c2.y, p.x, p.y)
}

private fun DrawScope.drawLivingAvatar(pose: LisaAvatarPose) {
    val s = min(size.width / 100f, size.height / 142f)
    val baseOx = (size.width - 100f * s) / 2f
    val baseOy = (size.height - 142f * s) / 2f
    val m = VM(baseOx + pose.offsetX * s, baseOy + pose.offsetY * s, s, pose.scale)

    drawBackdrop(m, pose)

    val yawRad = pose.yawDegrees * PI.toFloat() / 180f
    val cosYaw = cos(yawRad)
    val sinYaw = sin(yawRad)
    val backView = cosYaw < 0f
    val widthScale = (0.42f + 0.58f * abs(cosYaw)).coerceIn(0.35f, 1f)
    val sideShift = sinYaw * 2.4f
    val torsoShift = 15f * pose.sitAmount
    val sway = pose.skirtSway * 2.5f

    withTransform({
        scale(
            scaleX = widthScale,
            scaleY = 1f,
            pivot = Offset(m.px(50f), m.py(100f)),
        )
    }) {
        drawBackHair(m, pose, torsoShift, sideShift, sway)
        if (backView) drawBackDupatta(m, pose, torsoShift, sway * 0.4f)
        if (pose.sitAmount < 0.72f) {
            drawFeet(m, pose, (1f - pose.sitAmount * 1.35f).coerceIn(0f, 1f))
        }
        drawLehenga(m, pose, torsoShift, sway)
        rotate(degrees = pose.bodyLeanDeg, pivot = m.pt(50f, 76f + torsoShift)) {
            drawUpperBody(m, pose, torsoShift, sideShift, backView)
            if (backView) {
                drawHeadBack(m, pose, torsoShift, sideShift, sway * 0.25f)
            } else {
                drawHeadFront(m, pose, torsoShift, sideShift)
            }
            drawArmPair(m, pose, torsoShift)
        }
    }
}

private fun DrawScope.drawBackdrop(m: VM, pose: LisaAvatarPose) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFE2B0).copy(alpha = 0.55f),
                Color(0xFFFFF3DF).copy(alpha = 0.25f),
                Color.Transparent,
            ),
            center = m.pt(50f, 62f),
            radius = m.len(58f),
        ),
        radius = m.len(58f),
        center = m.pt(50f, 62f),
    )
    drawOval(
        color = Color(0xFF1B2559).copy(alpha = 0.10f),
        topLeft = m.pt(24f, 128f),
        size = Size(m.len(52f), m.len(7f)),
    )
}

private fun DrawScope.drawBackHair(
    m: VM,
    pose: LisaAvatarPose,
    torsoShift: Float,
    sideShift: Float,
    sway: Float,
) {
    val topY = 11.5f + torsoShift
    val endY = 89f + torsoShift
    val hair = Path().apply {
        moveV(m, 50f, topY)
        cubicV(m, 34f, topY - 1f, 27f, topY + 14f, 28f, topY + 34f)
        cubicV(m, 27f, topY + 52f, 24f, endY - 8f, 29f + sway, endY)
        cubicV(m, 36f, endY + 2f, 40f, endY - 4f, 43f, endY - 10f)
        lineV(m, 57f, endY - 10f)
        cubicV(m, 60f, endY - 4f, 64f, endY + 2f, 71f - sway, endY)
        cubicV(m, 76f, endY - 8f, 73f, topY + 52f, 72f, topY + 34f)
        cubicV(m, 73f, topY + 14f, 66f, topY - 1f, 50f, topY)
        close()
    }
    drawPath(
        path = hair,
        brush = Brush.verticalGradient(
            colors = listOf(AvHairDark, AvHairMid, AvHairDark),
            startY = m.py(topY),
            endY = m.py(endY),
        ),
    )
    val hl1 = Path().apply {
        moveV(m, 40f + sideShift, topY + 8f)
        cubicV(m, 33f, topY + 24f, 33f, topY + 44f, 35f + sway * 0.6f, endY - 16f)
    }
    drawPath(hl1, color = AvHairLight.copy(alpha = 0.42f), style = Stroke(width = m.len(1.5f), cap = StrokeCap.Round))
    val hl2 = Path().apply {
        moveV(m, 61f + sideShift, topY + 10f)
        cubicV(m, 67f, topY + 26f, 66f, topY + 42f, 64f + sway * 0.6f, endY - 20f)
    }
    drawPath(hl2, color = AvHairLight.copy(alpha = 0.28f), style = Stroke(width = m.len(1.1f), cap = StrokeCap.Round))
}

private fun DrawScope.drawBackDupatta(
    m: VM,
    pose: LisaAvatarPose,
    torsoShift: Float,
    sway: Float,
) {
    val topY = 47f + torsoShift
    val endY = 101f + torsoShift
    val veil = Path().apply {
        moveV(m, 35f, topY)
        quadV(m, 50f, topY - 6f, 65f, topY)
        cubicV(m, 69f, topY + 18f, 67f + sway, topY + 38f, 63f + sway, endY)
        quadV(m, 50f, endY + 3f, 37f + sway, endY)
        cubicV(m, 33f + sway, topY + 38f, 31f, topY + 18f, 35f, topY)
        close()
    }
    drawPath(
        path = veil,
        brush = Brush.verticalGradient(
            colors = listOf(
                AvGold.copy(alpha = 0.42f),
                AvBlueSky.copy(alpha = 0.24f),
                AvGold.copy(alpha = 0.30f),
            ),
            startY = m.py(topY),
            endY = m.py(endY),
        ),
    )
    drawPath(veil, color = AvGoldDeep.copy(alpha = 0.55f), style = Stroke(width = m.len(0.7f)))
    val border = Path().apply {
        moveV(m, 38f, topY + 8f)
        cubicV(m, 35f, topY + 30f, 35f + sway, topY + 44f, 38f + sway, endY - 3f)
    }
    drawPath(border, color = AvGoldLight.copy(alpha = 0.65f), style = Stroke(width = m.len(0.8f), cap = StrokeCap.Round))
    listOf(43f, 50f, 57f).forEachIndexed { index, x ->
        drawCircle(
            color = AvGoldLight.copy(alpha = 0.55f),
            radius = m.len(0.9f),
            center = m.pt(x + sideSway(index, sway), topY + 26f + index * 14f),
        )
    }
}

private fun sideSway(index: Int, sway: Float): Float = sway * (0.3f + index * 0.18f)

private fun DrawScope.drawFeet(m: VM, pose: LisaAvatarPose, alpha: Float) {
    if (alpha <= 0.02f) return
    val stride = pose.legStride
    val leftX = 43f + stride * 3.5f
    val leftY = 131.5f - max(0f, stride) * 2.4f
    val rightX = 57f - stride * 3.5f
    val rightY = 131.5f - max(0f, -stride) * 2.4f
    drawFoot(m, leftX, leftY, -1f, alpha)
    drawFoot(m, rightX, rightY, 1f, alpha)
}

private fun DrawScope.drawFoot(m: VM, cx: Float, cy: Float, dir: Float, alpha: Float) {
    drawLine(
        color = AvSkinShadow.copy(alpha = alpha),
        start = m.pt(cx, cy - 7f),
        end = m.pt(cx, cy - 2.5f),
        strokeWidth = m.len(3.1f),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = AvSkin.copy(alpha = alpha),
        start = m.pt(cx, cy - 6.8f),
        end = m.pt(cx, cy - 2.6f),
        strokeWidth = m.len(2.3f),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = AvGold.copy(alpha = alpha),
        start = m.pt(cx - 1.6f, cy - 4.2f),
        end = m.pt(cx + 1.6f, cy - 4.2f),
        strokeWidth = m.len(0.7f),
        cap = StrokeCap.Round,
    )
    val top = m.pt(cx - 3f + dir * 0.8f, cy - 1.8f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(AvBlueLight.copy(alpha = alpha), AvBlueDeep.copy(alpha = alpha)),
            startY = top.y,
            endY = top.y + m.len(3.3f),
        ),
        topLeft = top,
        size = Size(m.len(6.4f), m.len(3.4f)),
        cornerRadius = CornerRadius(m.len(1.8f), m.len(1.8f)),
    )
    drawLine(
        color = AvGold.copy(alpha = alpha),
        start = m.pt(cx - 2.2f + dir * 0.8f, cy - 0.6f),
        end = m.pt(cx + 2.4f + dir * 0.8f, cy - 0.6f),
        strokeWidth = m.len(0.6f),
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawLehenga(m: VM, pose: LisaAvatarPose, torsoShift: Float, sway: Float) {
    val topY = 76.5f + torsoShift
    val bottomY = 131.5f
    val topHalf = 11.5f
    val hemHalf = 25f + pose.sitAmount * 6.5f
    val hemCenter = 50f + sway

    val skirt = Path().apply {
        moveV(m, 50f - topHalf, topY)
        cubicV(m, 50f - topHalf - 5f, topY + 12f, hemCenter - hemHalf + 2f, bottomY - 20f, hemCenter - hemHalf, bottomY - 2f)
        quadV(m, hemCenter, bottomY + 2.5f, hemCenter + hemHalf, bottomY - 2f)
        cubicV(m, hemCenter + hemHalf - 2f, bottomY - 20f, 50f + topHalf + 5f, topY + 12f, 50f + topHalf, topY)
        close()
    }
    drawPath(
        path = skirt,
        brush = Brush.verticalGradient(
            colors = listOf(AvBlueDeep, AvBlue, AvBlueLight, AvBlue, AvBlueDeep),
            startY = m.py(topY),
            endY = m.py(bottomY),
        ),
    )

    // Pleats / folds.
    for (index in -2..2) {
        val fx = index / 2f
        val pTop = m.pt(50f + fx * (topHalf - 2f), topY + 3f)
        val pMid = m.pt(hemCenter + fx * hemHalf * 0.70f, (topY + bottomY) * 0.54f)
        val pBot = m.pt(hemCenter + fx * hemHalf * 0.92f, bottomY - 5f)
        val fold = Path().apply {
            moveTo(pTop.x, pTop.y)
            quadraticBezierTo(pMid.x, pMid.y, pBot.x, pBot.y)
        }
        drawPath(
            path = fold,
            color = if (index % 2 == 0) AvBlueDeep.copy(alpha = 0.42f) else AvBlueSky.copy(alpha = 0.28f),
            style = Stroke(width = m.len(if (index == 0) 1.1f else 0.8f), cap = StrokeCap.Round),
        )
    }

    // Gold zari motifs.
    val motifs = listOf(
        Triple(-0.62f, 0.42f, 1.1f),
        Triple(-0.30f, 0.24f, 0.9f),
        Triple(0.0f, 0.50f, 1.25f),
        Triple(0.32f, 0.27f, 0.9f),
        Triple(0.62f, 0.44f, 1.1f),
    )
    motifs.forEach { (fx, fy, r) ->
        val mx = hemCenter + fx * hemHalf * 0.86f
        val my = topY + (bottomY - topY) * fy
        drawCircle(color = AvGold.copy(alpha = 0.88f), radius = m.len(r), center = m.pt(mx, my))
        drawCircle(color = AvBlueDeep, radius = m.len(r * 0.42f), center = m.pt(mx, my))
    }

    // Gold border near hem.
    val borderLine = Path().apply {
        moveV(m, hemCenter - hemHalf + 0.8f, bottomY - 6.8f)
        quadV(m, hemCenter, bottomY - 2.6f, hemCenter + hemHalf - 0.8f, bottomY - 6.8f)
    }
    drawPath(borderLine, color = AvGoldLight.copy(alpha = 0.85f), style = Stroke(width = m.len(0.75f), cap = StrokeCap.Round))

    val band = Path().apply {
        moveV(m, hemCenter - hemHalf, bottomY - 4.4f)
        quadV(m, hemCenter, bottomY - 0.6f, hemCenter + hemHalf, bottomY - 4.4f)
        lineV(m, hemCenter + hemHalf - 0.5f, bottomY - 0.4f)
        quadV(m, hemCenter, bottomY + 3.4f, hemCenter - hemHalf + 0.5f, bottomY - 0.4f)
        close()
    }
    drawPath(
        path = band,
        brush = Brush.verticalGradient(
            colors = listOf(AvGoldLight, AvGold, AvGoldDeep),
            startY = m.py(bottomY - 4.5f),
            endY = m.py(bottomY + 3.5f),
        ),
    )

    // Waistband (kamarbandh) + tassels.
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(AvGoldLight, AvGold, AvGoldDeep),
            startY = m.py(topY - 2.5f),
            endY = m.py(topY + 2.2f),
        ),
        topLeft = m.pt(50f - topHalf - 0.8f, topY - 2.5f),
        size = Size(m.len((topHalf + 0.8f) * 2f), m.len(4.7f)),
        cornerRadius = CornerRadius(m.len(1.6f), m.len(1.6f)),
    )
    drawLine(
        color = AvGoldDeep,
        start = m.pt(50f - topHalf - 0.3f, topY + 0.8f),
        end = m.pt(50f - topHalf - 1.4f, topY + 6.5f),
        strokeWidth = m.len(0.7f),
        cap = StrokeCap.Round,
    )
    drawCircle(color = AvGoldLight, radius = m.len(0.75f), center = m.pt(50f - topHalf - 1.4f, topY + 6.9f))
    drawCircle(color = AvGold, radius = m.len(0.55f), center = m.pt(50f + topHalf + 0.3f, topY + 1.4f))
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun DrawScope.drawUpperBody(
    m: VM,
    pose: LisaAvatarPose,
    torsoShift: Float,
    sideShift: Float,
    backView: Boolean,
) {
    val cx = 50f
    val neckTop = 40.5f + torsoShift
    val neckBottom = 55f + torsoShift
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(AvSkinDeep, AvSkin, AvSkinLight),
            startY = m.py(neckTop),
            endY = m.py(neckBottom),
        ),
        topLeft = m.pt(cx - 3.4f + sideShift * 0.5f, neckTop),
        size = Size(m.len(6.8f), m.len(13f)),
        cornerRadius = CornerRadius(m.len(2.4f), m.len(2.4f)),
    )
    drawLine(
        color = AvSkinDeep.copy(alpha = 0.55f),
        start = m.pt(cx - 3.0f, neckTop + 7.6f),
        end = m.pt(cx - 0.6f, neckTop + 9.4f),
        strokeWidth = m.len(0.5f),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = AvSkinDeep.copy(alpha = 0.55f),
        start = m.pt(cx + 3.0f, neckTop + 7.6f),
        end = m.pt(cx + 0.6f, neckTop + 9.4f),
        strokeWidth = m.len(0.5f),
        cap = StrokeCap.Round,
    )

    if (!backView) {
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(AvSkinShadow, AvSkinLight, AvSkin),
                startY = m.py(69f + torsoShift),
                endY = m.py(77f + torsoShift),
            ),
            topLeft = m.pt(cx - 9.2f, 69.5f + torsoShift),
            size = Size(m.len(18.4f), m.len(8.5f)),
            cornerRadius = CornerRadius(m.len(2.5f), m.len(2.5f)),
        )
        // Belly button hint
        drawCircle(
            color = AvSkinDeep.copy(alpha = 0.55f),
            radius = m.len(0.35f),
            center = m.pt(cx, 73.8f + torsoShift),
        )
    }

    // Black choli / blouse.
    val blouse = Path().apply {
        moveV(m, cx - 11.5f, 52.6f + torsoShift)
        cubicV(m, cx - 14.6f, 54.6f + torsoShift, cx - 14.6f, 64f + torsoShift, cx - 10.2f, 69.2f + torsoShift)
        cubicV(m, cx - 9.4f, 71.2f + torsoShift, cx - 9.6f, 73.4f + torsoShift, cx - 9.8f, 75.6f + torsoShift)
        lineV(m, cx + 9.8f, 75.6f + torsoShift)
        cubicV(m, cx + 9.6f, 73.4f + torsoShift, cx + 9.4f, 71.2f + torsoShift, cx + 10.2f, 69.2f + torsoShift)
        cubicV(m, cx + 14.6f, 64f + torsoShift, cx + 14.6f, 54.6f + torsoShift, cx + 11.5f, 52.6f + torsoShift)
        quadV(m, cx + 5.6f, 50.6f + torsoShift, cx, 51.4f + torsoShift)
        quadV(m, cx - 5.6f, 50.6f + torsoShift, cx - 11.5f, 52.6f + torsoShift)
        close()
    }
    drawPath(
        path = blouse,
        brush = Brush.verticalGradient(
            colors = listOf(AvBlouseLight, AvBlouse, AvBlouse, Color(0xFF0B0A12)),
            startY = m.py(50f + torsoShift),
            endY = m.py(76f + torsoShift),
        ),
    )
    val sheenL = Path().apply {
        moveV(m, cx - 9.2f, 55f + torsoShift)
        cubicV(m, cx - 11.8f, 59f + torsoShift, cx - 11.4f, 64f + torsoShift, cx - 8.8f, 68f + torsoShift)
    }
    drawPath(sheenL, color = Color.White.copy(alpha = 0.10f), style = Stroke(width = m.len(1.3f), cap = StrokeCap.Round))
    val sheenR = Path().apply {
        moveV(m, cx + 9.6f, 55.4f + torsoShift)
        cubicV(m, cx + 12f, 59f + torsoShift, cx + 11.6f, 63f + torsoShift, cx + 9.4f, 66.4f + torsoShift)
    }
    drawPath(sheenR, color = Color.White.copy(alpha = 0.07f), style = Stroke(width = m.len(1.0f), cap = StrokeCap.Round))
    drawLine(
        color = AvGold,
        start = m.pt(cx - 9.7f, 75.3f + torsoShift),
        end = m.pt(cx + 9.7f, 75.3f + torsoShift),
        strokeWidth = m.len(1.1f),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = AvGoldLight.copy(alpha = 0.8f),
        start = m.pt(cx - 9.2f, 75.0f + torsoShift),
        end = m.pt(cx + 9.2f, 75.0f + torsoShift),
        strokeWidth = m.len(0.35f),
        cap = StrokeCap.Round,
    )

    if (backView) {
        drawLine(
            color = AvGold,
            start = m.pt(40.5f, 52.8f + torsoShift),
            end = m.pt(59.5f, 52.8f + torsoShift),
            strokeWidth = m.len(0.8f),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = AvGoldDeep,
            start = m.pt(cx, 53f + torsoShift),
            end = m.pt(cx + 1.5f, 60f + torsoShift),
            strokeWidth = m.len(0.55f),
            cap = StrokeCap.Round,
        )
        drawCircle(color = AvGold, radius = m.len(0.8f), center = m.pt(cx + 1.5f, 60.4f + torsoShift))
        val drape = Path().apply {
            moveV(m, 38f, 52.5f + torsoShift)
            quadV(m, 50f, 49.5f + torsoShift, 62f, 52.5f + torsoShift)
            cubicV(m, 64f, 60f + torsoShift, 63f, 69f + torsoShift, 61f, 78f + torsoShift)
            quadV(m, 50f, 81f + torsoShift, 39f, 78f + torsoShift)
            cubicV(m, 37f, 69f + torsoShift, 36f, 60f + torsoShift, 38f, 52.5f + torsoShift)
            close()
        }
        drawPath(
            path = drape,
            brush = Brush.verticalGradient(
                colors = listOf(
                    AvBlueSky.copy(alpha = 0.55f),
                    AvGold.copy(alpha = 0.38f),
                    AvBlueLight.copy(alpha = 0.48f),
                ),
                startY = m.py(50f + torsoShift),
                endY = m.py(80f + torsoShift),
            ),
        )
        drawPath(drape, color = AvGoldLight.copy(alpha = 0.7f), style = Stroke(width = m.len(0.65f)))
        listOf(43f to 60f, 57f to 60f, 50f to 69f, 44f to 75f, 56f to 75f).forEach { (mx, my) ->
            drawCircle(color = AvGoldLight.copy(alpha = 0.75f), radius = m.len(0.85f), center = m.pt(mx, my + torsoShift))
        }
    } else {
        // Sweetheart neckline skin patch.
        val neckline = Path().apply {
            moveV(m, cx - 7.2f, 52f + torsoShift)
            cubicV(m, cx - 4.4f, 51.2f + torsoShift, cx - 2.6f, 55.6f + torsoShift, cx, 56.8f + torsoShift)
            cubicV(m, cx + 2.6f, 55.6f + torsoShift, cx + 4.4f, 51.2f + torsoShift, cx + 7.2f, 52f + torsoShift)
            cubicV(m, cx + 4.4f, 53.6f + torsoShift, cx + 2.4f, 53.8f + torsoShift, cx, 55.4f + torsoShift)
            cubicV(m, cx - 2.4f, 53.8f + torsoShift, cx - 4.4f, 53.6f + torsoShift, cx - 7.2f, 52f + torsoShift)
            close()
        }
        drawPath(
            path = neckline,
            brush = Brush.verticalGradient(
                colors = listOf(AvSkin, AvSkinLight),
                startY = m.py(50f + torsoShift),
                endY = m.py(57f + torsoShift),
            ),
        )
        val trim = Path().apply {
            moveV(m, cx - 7.4f, 52.2f + torsoShift)
            cubicV(m, cx - 4.6f, 51.4f + torsoShift, cx - 2.6f, 55.8f + torsoShift, cx, 57f + torsoShift)
            cubicV(m, cx + 2.6f, 55.8f + torsoShift, cx + 4.6f, 51.4f + torsoShift, cx + 7.4f, 52.2f + torsoShift)
        }
        drawPath(trim, color = AvGold, style = Stroke(width = m.len(0.95f), cap = StrokeCap.Round))
        drawPath(trim, color = AvGoldLight.copy(alpha = 0.7f), style = Stroke(width = m.len(0.35f), cap = StrokeCap.Round))

        // Front dupatta pallu: from left shoulder across to right waist.
        val pallu = Path().apply {
            moveV(m, 37.2f, 52.4f + torsoShift)
            lineV(m, 44.2f, 52.0f + torsoShift)
            cubicV(m, 48.4f, 58f + torsoShift, 55.6f, 66.4f + torsoShift, 61.2f, 73.6f + torsoShift)
            lineV(m, 59.6f, 76.8f + torsoShift)
            cubicV(m, 53f, 69f + torsoShift, 45.6f, 61.4f + torsoShift, 38.4f, 56.4f + torsoShift)
            close()
        }
        drawPath(
            path = pallu,
            brush = Brush.linearGradient(
                colors = listOf(
                    AvBlueLight.copy(alpha = 0.72f),
                    AvBlue.copy(alpha = 0.62f),
                    AvGold.copy(alpha = 0.55f),
                ),
                start = m.pt(38f, 52f + torsoShift),
                end = m.pt(60f, 77f + torsoShift),
            ),
        )
        drawPath(pallu, color = AvGoldLight.copy(alpha = 0.85f), style = Stroke(width = m.len(0.7f)))
        listOf(43.5f to 57f, 48f to 62.5f, 52.5f to 67f, 56.5f to 71.5f).forEachIndexed { index, (px, py) ->
            drawCircle(color = AvGoldLight.copy(alpha = 0.85f), radius = m.len(0.7f), center = m.pt(px, py + torsoShift))
            if (index % 2 == 0) {
                drawCircle(color = AvBlueDeep.copy(alpha = 0.6f), radius = m.len(0.32f), center = m.pt(px, py + torsoShift))
            }
        }

        // Choker necklace + beads.
        val choker = Path().apply {
            moveV(m, cx - 5.6f, 53.2f + torsoShift)
            quadV(m, cx, 58.8f + torsoShift, cx + 5.6f, 53.2f + torsoShift)
        }
        drawPath(choker, color = AvGoldDeep, style = Stroke(width = m.len(1.2f), cap = StrokeCap.Round))
        drawPath(choker, color = AvGoldLight, style = Stroke(width = m.len(0.6f), cap = StrokeCap.Round))
        listOf(-3.6f to 55.4f, -1.8f to 56.9f, 0f to 57.5f, 1.8f to 56.9f, 3.6f to 55.4f).forEach { (bx, by) ->
            drawCircle(color = AvGoldLight, radius = m.len(0.45f), center = m.pt(cx + bx, by + torsoShift))
        }
        // Long chain + blue-gold pendant.
        val chain = Path().apply {
            moveV(m, cx - 5.2f, 53.6f + torsoShift)
            cubicV(m, cx - 5.4f, 60.5f + torsoShift, cx - 2.4f, 63.6f + torsoShift, cx, 64.6f + torsoShift)
            cubicV(m, cx + 2.4f, 63.6f + torsoShift, cx + 5.4f, 60.5f + torsoShift, cx + 5.2f, 53.6f + torsoShift)
        }
        drawPath(chain, color = AvGold, style = Stroke(width = m.len(0.55f), cap = StrokeCap.Round))
        val pendant = m.pt(cx, 65.4f + torsoShift)
        val pendantPath = Path().apply {
            moveTo(pendant.x, pendant.y - m.len(1.9f))
            lineTo(pendant.x + m.len(1.5f), pendant.y)
            lineTo(pendant.x, pendant.y + m.len(1.9f))
            lineTo(pendant.x - m.len(1.5f), pendant.y)
            close()
        }
        drawPath(
            path = pendantPath,
            brush = Brush.radialGradient(
                colors = listOf(AvBlueSky, AvBlue, AvGoldDeep),
                center = pendant,
                radius = m.len(2.2f),
            ),
        )
        drawPath(pendantPath, color = AvGoldLight, style = Stroke(width = m.len(0.45f)))
        drawCircle(color = AvGoldLight, radius = m.len(0.5f), center = pendant)
    }
}

private fun DrawScope.drawArmPair(m: VM, pose: LisaAvatarPose, torsoShift: Float) {
    val leftShoulder = LisaPoint(36.2f, 57.6f + torsoShift)
    val rightShoulder = LisaPoint(63.8f, 57.6f + torsoShift)
    val leftTarget = LisaPoint(pose.leftArm.handX, pose.leftArm.handY + torsoShift)
    val rightTarget = LisaPoint(pose.rightArm.handX, pose.rightArm.handY + torsoShift)
    // The arm whose hand sits higher (smaller y) is drawn last so it overlaps the face cleanly.
    if (leftTarget.y >= rightTarget.y) {
        drawArm(m, leftShoulder, leftTarget, pose.leftArm.handAngle, -1f)
        drawArm(m, rightShoulder, rightTarget, pose.rightArm.handAngle, 1f)
    } else {
        drawArm(m, rightShoulder, rightTarget, pose.rightArm.handAngle, 1f)
        drawArm(m, leftShoulder, leftTarget, pose.leftArm.handAngle, -1f)
    }
}

private fun DrawScope.drawArm(
    m: VM,
    shoulder: LisaPoint,
    target: LisaPoint,
    handAngle: Float,
    outwardSign: Float,
) {
    val solution = LisaAvatarRig.solveArm(
        shoulder = shoulder,
        target = target,
        outwardSign = outwardSign,
    )
    val elbow = solution.elbow
    val hand = solution.hand
    val skinBrush = Brush.linearGradient(
        colors = listOf(AvSkinLight, AvSkin, AvSkinShadow),
        start = m.pt(shoulder.x, shoulder.y),
        end = m.pt(hand.x, hand.y),
    )
    // Upper arm.
    drawLine(
        color = AvSkinShadow,
        start = m.pt(shoulder.x, shoulder.y),
        end = m.pt(elbow.x, elbow.y),
        strokeWidth = m.len(3.7f),
        cap = StrokeCap.Round,
    )
    drawLine(
        brush = skinBrush,
        start = m.pt(shoulder.x, shoulder.y),
        end = m.pt(elbow.x, elbow.y),
        strokeWidth = m.len(3.1f),
        cap = StrokeCap.Round,
    )
    // Forearm.
    drawLine(
        color = AvSkinShadow,
        start = m.pt(elbow.x, elbow.y),
        end = m.pt(hand.x, hand.y),
        strokeWidth = m.len(3.3f),
        cap = StrokeCap.Round,
    )
    drawLine(
        brush = skinBrush,
        start = m.pt(elbow.x, elbow.y),
        end = m.pt(hand.x, hand.y),
        strokeWidth = m.len(2.7f),
        cap = StrokeCap.Round,
    )
    drawCircle(color = AvSkin, radius = m.len(1.5f), center = m.pt(elbow.x, elbow.y))

    // Black blouse sleeve cap + gold trim.
    val shoulderPt = m.pt(shoulder.x, shoulder.y)
    val sleeveEnd = m.pt(
        shoulder.x + (elbow.x - shoulder.x) * 0.46f,
        shoulder.y + (elbow.y - shoulder.y) * 0.46f,
    )
    drawLine(color = AvBlouse, start = shoulderPt, end = sleeveEnd, strokeWidth = m.len(4.9f), cap = StrokeCap.Round)
    drawLine(
        color = AvBlouseLight.copy(alpha = 0.6f),
        start = m.pt(shoulder.x - 0.6f * outwardSign, shoulder.y - 0.8f),
        end = m.pt(sleeveEnd.x - 0.5f * outwardSign, sleeveEnd.y),
        strokeWidth = m.len(1.2f),
        cap = StrokeCap.Round,
    )
    val edgeRad = (LisaAvatarRig.segmentAngleDeg(shoulder, elbow) + 90f) * PI.toFloat() / 180f
    val edgeHalf = m.len(2.3f)
    val e1 = Offset(sleeveEnd.x + cos(edgeRad) * edgeHalf, sleeveEnd.y + sin(edgeRad) * edgeHalf)
    val e2 = Offset(sleeveEnd.x - cos(edgeRad) * edgeHalf, sleeveEnd.y - sin(edgeRad) * edgeHalf)
    drawLine(color = AvGold, start = e1, end = e2, strokeWidth = m.len(0.75f), cap = StrokeCap.Round)

    // Bangles near the wrist.
    val foreVecX = hand.x - elbow.x
    val foreVecY = hand.y - elbow.y
    val foreLen = kotlin.math.hypot(foreVecX, foreVecY).coerceAtLeast(0.01f)
    val ux = foreVecX / foreLen
    val uy = foreVecY / foreLen
    val perpX = -uy
    val perpY = ux
    val bc = m.pt(elbow.x + foreVecX * 0.78f, elbow.y + foreVecY * 0.78f)
    val b1 = Offset(bc.x + perpX * m.len(1.7f), bc.y + perpY * m.len(1.7f))
    val b2 = Offset(bc.x - perpX * m.len(1.7f), bc.y - perpY * m.len(1.7f))
    drawLine(color = AvGoldLight, start = b1, end = b2, strokeWidth = m.len(1.25f), cap = StrokeCap.Round)
    drawLine(color = AvGoldDeep, start = b1, end = b2, strokeWidth = m.len(0.6f), cap = StrokeCap.Round)
    drawLine(
        color = AvBlueLight,
        start = Offset(b1.x - ux * m.len(0.95f), b1.y - uy * m.len(0.95f)),
        end = Offset(b2.x - ux * m.len(0.95f), b2.y - uy * m.len(0.95f)),
        strokeWidth = m.len(0.65f),
        cap = StrokeCap.Round,
    )

    val baseAngle = LisaAvatarRig.segmentAngleDeg(elbow, hand)
    drawHand(m, hand, baseAngle + handAngle)
}

private fun DrawScope.drawHand(m: VM, hand: LisaPoint, directionDeg: Float) {
    val center = m.pt(hand.x, hand.y)
    drawCircle(color = AvSkinShadow, radius = m.len(2.9f), center = center)
    drawCircle(color = AvSkin, radius = m.len(2.5f), center = center)
    drawCircle(
        color = AvSkinLight.copy(alpha = 0.8f),
        radius = m.len(1.45f),
        center = Offset(center.x - m.len(0.4f), center.y - m.len(0.5f)),
    )
    rotate(degrees = directionDeg, pivot = center) {
        val fingerSpecs = listOf(-1.45f to 2.5f, -0.5f to 2.95f, 0.5f to 2.85f, 1.45f to 2.35f)
        fingerSpecs.forEach { (offsetY, len) ->
            val p1 = Offset(center.x + m.len(1.4f), center.y + m.len(offsetY))
            val p2 = Offset(center.x + m.len(1.4f + len), center.y + m.len(offsetY * 1.12f))
            drawLine(color = AvSkinShadow, start = p1, end = p2, strokeWidth = m.len(1.2f), cap = StrokeCap.Round)
            drawLine(color = AvSkinLight, start = p1, end = p2, strokeWidth = m.len(0.85f), cap = StrokeCap.Round)
        }
        val t1 = Offset(center.x + m.len(0.2f), center.y - m.len(1.6f))
        val t2 = Offset(center.x + m.len(2.2f), center.y - m.len(3.0f))
        drawLine(color = AvSkinShadow, start = t1, end = t2, strokeWidth = m.len(1.25f), cap = StrokeCap.Round)
        drawLine(color = AvSkinLight, start = t1, end = t2, strokeWidth = m.len(0.9f), cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawHeadFront(
    m: VM,
    pose: LisaAvatarPose,
    torsoShift: Float,
    sideShift: Float,
) {
    val hc = 50f + sideShift * 0.7f
    val ty = torsoShift + pose.headNodDeg * 0.07f
    rotate(degrees = pose.headTiltDeg, pivot = m.pt(hc, 41f + torsoShift)) {
        drawHeadFrontInner(m, pose, hc, ty)
    }
}

private fun DrawScope.drawHeadFrontInner(
    m: VM,
    pose: LisaAvatarPose,
    hc: Float,
    ty: Float,
) {
    val emotion = pose.emotion
    val lip = pose.lipSync
    val yawShift = pose.headYaw
    val hx = hc + yawShift * 3.2f
    val featShift = yawShift * 1.5f

    // Face silhouette.
    val face = Path().apply {
        moveV(m, hx, 16.4f + ty)
        cubicV(m, hx + 6.2f, 16.4f + ty, hx + 10.3f, 21.6f + ty, hx + 10.1f, 28.8f + ty)
        cubicV(m, hx + 9.9f, 33.6f + ty, hx + 8.2f, 38.2f + ty, hx + 4.6f, 41.0f + ty)
        cubicV(m, hx + 2.8f, 42.4f + ty, hx + 1.2f, 42.8f + ty, hx, 42.8f + ty)
        cubicV(m, hx - 1.2f, 42.8f + ty, hx - 2.8f, 42.4f + ty, hx - 4.6f, 41.0f + ty)
        cubicV(m, hx - 8.2f, 38.2f + ty, hx - 9.9f, 33.6f + ty, hx - 10.1f, 28.8f + ty)
        cubicV(m, hx - 10.3f, 21.6f + ty, hx - 6.2f, 16.4f + ty, hx, 16.4f + ty)
        close()
    }
    drawPath(
        path = face,
        brush = Brush.radialGradient(
            colors = listOf(AvSkinLight, AvSkin, Color(0xFFE3A886), AvSkinShadow),
            center = m.pt(hx - 1.6f, 27.6f + ty),
            radius = m.len(19f),
        ),
    )
    drawPath(face, color = AvSkinDeep.copy(alpha = 0.32f), style = Stroke(width = m.len(0.5f)))

    // Cheek blush + highlights.
    listOf(-5.0f, 5.0f).forEach { dx ->
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFE98A82).copy(alpha = 0.34f), Color.Transparent),
                center = m.pt(hx + dx, 34.6f + ty),
                radius = m.len(3.8f),
            ),
            radius = m.len(3.8f),
            center = m.pt(hx + dx, 34.6f + ty),
        )
    }
    drawOval(
        color = Color.White.copy(alpha = 0.14f),
        topLeft = m.pt(hx - 4.6f, 19.2f + ty),
        size = Size(m.len(7.6f), m.len(3.0f)),
    )
    drawOval(
        color = Color.White.copy(alpha = 0.12f),
        topLeft = m.pt(hx - 7.4f, 32.6f + ty),
        size = Size(m.len(2.6f), m.len(2.2f)),
    )
    drawOval(
        color = Color.White.copy(alpha = 0.12f),
        topLeft = m.pt(hx + 4.8f, 32.6f + ty),
        size = Size(m.len(2.6f), m.len(2.2f)),
    )

    // Eyes + brows.
    val eyeY = 28.7f + ty
    val exL = hx - 4.2f + featShift
    val exR = hx + 4.2f + featShift
    drawEye(m, exL, eyeY, left = true, pose = pose, emotion = emotion)
    drawEye(m, exR, eyeY, left = false, pose = pose, emotion = emotion)
    drawBrow(m, exL, eyeY, left = true, emotion = emotion)
    drawBrow(m, exR, eyeY, left = false, emotion = emotion)

    // Nose + gold nose pin.
    val nx = hx + featShift * 0.6f
    val nose = Path().apply {
        moveV(m, nx + 0.35f, 29.4f + ty)
        cubicV(m, nx + 0.75f, 31.2f + ty, nx + 1.25f, 33.0f + ty, nx + 0.75f, 34.1f + ty)
        quadV(m, nx + 0.1f, 34.7f + ty, nx - 0.55f, 34.2f + ty)
    }
    drawPath(nose, color = AvSkinDeep.copy(alpha = 0.72f), style = Stroke(width = m.len(0.5f), cap = StrokeCap.Round))
    drawCircle(color = AvGoldLight, radius = m.len(0.46f), center = m.pt(nx, 33.0f + ty))
    drawCircle(color = AvGoldDeep, radius = m.len(0.52f), center = m.pt(nx, 33.0f + ty), style = Stroke(width = m.len(0.2f)))

    // Lips.
    drawLips(m, hx + featShift * 0.7f, 37.3f + ty, emotion, lip)
    drawLine(
        color = AvSkinDeep.copy(alpha = 0.30f),
        start = m.pt(hx + featShift * 0.7f - 1.5f, 41.5f + ty),
        end = m.pt(hx + featShift * 0.7f + 1.5f, 41.5f + ty),
        strokeWidth = m.len(0.45f),
        cap = StrokeCap.Round,
    )

    // Hair crown with center parting and shine.
    val crown = Path().apply {
        moveV(m, hc - 11.4f, 35.5f + ty)
        cubicV(m, hc - 12.8f, 25.5f + ty, hc - 10.4f, 12.6f + ty, hc, 11.2f + ty)
        cubicV(m, hc + 10.4f, 12.6f + ty, hc + 12.8f, 25.5f + ty, hc + 11.4f, 35.5f + ty)
        cubicV(m, hc + 10.6f, 31.0f + ty, hc + 10.2f, 25.6f + ty, hc + 7.4f, 21.6f + ty)
        cubicV(m, hc + 5.8f, 19.2f + ty, hc + 2.4f, 18.2f + ty, hc, 16.6f + ty)
        cubicV(m, hc - 2.4f, 18.2f + ty, hc - 5.8f, 19.2f + ty, hc - 7.4f, 21.6f + ty)
        cubicV(m, hc - 10.2f, 25.6f + ty, hc - 10.6f, 31.0f + ty, hc - 11.4f, 35.5f + ty)
        close()
    }
    drawPath(
        path = crown,
        brush = Brush.verticalGradient(
            colors = listOf(AvHairMid, AvHairDark, AvHairDark),
            startY = m.py(11f + ty),
            endY = m.py(36f + ty),
        ),
    )
    val shineL = Path().apply {
        moveV(m, hc - 8.6f, 24.4f + ty)
        cubicV(m, hc - 7.6f, 16.6f + ty, hc - 3.2f, 13.4f + ty, hc - 0.8f, 13.2f + ty)
    }
    drawPath(shineL, color = AvHairLight.copy(alpha = 0.62f), style = Stroke(width = m.len(1.25f), cap = StrokeCap.Round))
    val shineR = Path().apply {
        moveV(m, hc + 8.8f, 25.0f + ty)
        cubicV(m, hc + 7.6f, 17.6f + ty, hc + 4.0f, 14.6f + ty, hc + 1.6f, 14.2f + ty)
    }
    drawPath(shineR, color = AvHairLight.copy(alpha = 0.42f), style = Stroke(width = m.len(0.9f), cap = StrokeCap.Round))
    drawLine(
        color = AvHairDark,
        start = m.pt(hc, 11.4f + ty),
        end = m.pt(hc, 16.7f + ty),
        strokeWidth = m.len(0.55f),
        cap = StrokeCap.Round,
    )

    // Side locks framing the face.
    listOf(-1f, 1f).forEach { sign ->
        val lock = Path().apply {
            moveV(m, hc + sign * 8.6f, 20.0f + ty)
            cubicV(m, hc + sign * 11.6f, 24.0f + ty, hc + sign * 12.4f, 33.0f + ty, hc + sign * 11.2f, 40.4f + ty)
            cubicV(m, hc + sign * 10.6f, 44.0f + ty, hc + sign * 10.2f, 47.2f + ty, hc + sign * 9.4f, 50.0f + ty)
            cubicV(m, hc + sign * 8.6f, 45.2f + ty, hc + sign * 8.8f, 39.2f + ty, hc + sign * 9.0f, 34.2f + ty)
            cubicV(m, hc + sign * 9.0f, 28.2f + ty, hc + sign * 8.2f, 23.2f + ty, hc + sign * 8.6f, 20.0f + ty)
            close()
        }
        drawPath(
            path = lock,
            brush = Brush.verticalGradient(
                colors = listOf(AvHairMid, AvHairDark, AvHairDark),
                startY = m.py(20f + ty),
                endY = m.py(50f + ty),
            ),
        )
        val lockShine = Path().apply {
            moveV(m, hc + sign * 10.2f, 25.5f + ty)
            cubicV(m, hc + sign * 11.2f, 31.5f + ty, hc + sign * 11.0f, 38.0f + ty, hc + sign * 10.2f, 44.0f + ty)
        }
        drawPath(lockShine, color = AvHairLight.copy(alpha = 0.36f), style = Stroke(width = m.len(0.55f), cap = StrokeCap.Round))
    }

    // Maang tikka on the parting.
    drawLine(
        color = AvGold,
        start = m.pt(hc, 12.0f + ty),
        end = m.pt(hc, 16.0f + ty),
        strokeWidth = m.len(0.5f),
        cap = StrokeCap.Round,
    )
    drawCircle(color = AvGoldDeep, radius = m.len(1.25f), center = m.pt(hc, 16.9f + ty))
    drawCircle(color = AvGoldLight, radius = m.len(0.98f), center = m.pt(hc, 16.9f + ty))
    drawCircle(color = AvBlue, radius = m.len(0.5f), center = m.pt(hc, 16.9f + ty))
    drawCircle(color = AvGoldLight, radius = m.len(0.36f), center = m.pt(hc, 18.5f + ty))

    // Jhumka earrings dangling over the side locks.
    drawJhumka(m, hc - 10.9f, 33.2f + ty)
    drawJhumka(m, hc + 10.9f, 33.2f + ty)
}

private fun DrawScope.drawEye(
    m: VM,
    ex: Float,
    ey: Float,
    left: Boolean,
    pose: LisaAvatarPose,
    emotion: LisaAvatarEmotionState,
) {
    val dir = if (left) -1f else 1f
    val eyeOpen = ((1f - pose.blink) * (1f - 0.26f * emotion.eyeSquint) + emotion.eyeWide * 0.20f)
        .coerceIn(0.05f, 1.3f)
    val w = 4.6f
    val h = (2.35f * eyeOpen).coerceAtLeast(0.22f)

    // Eyeshadow tint.
    drawOval(
        color = Color(0xFFB06A6E).copy(alpha = 0.16f),
        topLeft = m.pt(ex - w * 0.62f, ey - 2.2f),
        size = Size(m.len(w * 1.24f), m.len(3.6f)),
    )
    // Sclera.
    drawOval(
        color = Color(0xFFFBF4EE),
        topLeft = m.pt(ex - w / 2f, ey - h / 2f),
        size = Size(m.len(w), m.len(h)),
    )
    if (eyeOpen > 0.26f) {
        val irisR = min(1.15f, 0.95f * eyeOpen + 0.12f)
        val ix = ex + pose.gazeX.coerceIn(-1f, 1f) * 1.05f
        val iy = ey + pose.gazeY.coerceIn(-1f, 1f) * 0.55f * eyeOpen
        drawCircle(color = Color(0xFF5B3423), radius = m.len(irisR), center = m.pt(ix, iy))
        drawCircle(
            color = Color(0xFF2A1710),
            radius = m.len(irisR),
            center = m.pt(ix, iy),
            style = Stroke(width = m.len(0.26f)),
        )
        drawCircle(color = Color(0xFF120B09), radius = m.len(irisR * 0.48f), center = m.pt(ix, iy))
        drawCircle(color = Color.White.copy(alpha = 0.95f), radius = m.len(irisR * 0.32f), center = m.pt(ix - 0.34f, iy - 0.36f))
        drawCircle(color = Color.White.copy(alpha = 0.65f), radius = m.len(irisR * 0.16f), center = m.pt(ix + 0.36f, iy + 0.32f))
    }
    // Upper lash line + wing.
    val lashY = ey - h * 0.5f
    val lash = Path().apply {
        moveV(m, ex - w * 0.56f, ey + 0.05f)
        cubicV(m, ex - w * 0.30f, lashY - 0.72f * eyeOpen, ex + w * 0.30f, lashY - 0.72f * eyeOpen, ex + w * 0.56f, ey + 0.05f)
    }
    drawPath(lash, color = Color(0xFF1A1116), style = Stroke(width = m.len(0.62f), cap = StrokeCap.Round))
    val outerX = ex + w * 0.56f * dir
    drawLine(
        color = Color(0xFF1A1116),
        start = m.pt(outerX, ey + 0.05f),
        end = m.pt(outerX + dir * 1.25f, ey - 0.72f - 0.3f * eyeOpen),
        strokeWidth = m.len(0.55f),
        cap = StrokeCap.Round,
    )
    // Lower lash hint.
    val lower = Path().apply {
        moveV(m, ex - w * 0.40f, ey + h * 0.5f + 0.15f)
        quadV(m, ex, ey + h * 0.5f + 0.52f, ex + w * 0.40f, ey + h * 0.5f + 0.15f)
    }
    drawPath(lower, color = AvSkinDeep.copy(alpha = 0.5f), style = Stroke(width = m.len(0.38f), cap = StrokeCap.Round))
}

private fun DrawScope.drawBrow(
    m: VM,
    ex: Float,
    ey: Float,
    left: Boolean,
    emotion: LisaAvatarEmotionState,
) {
    val dir = if (left) -1f else 1f
    val raise = emotion.browRaise
    val sad = if (emotion.expression == LisaAvatarExpression.SAD) 1f else 0f
    val innerX = ex - dir * 2.7f
    val outerX = ex + dir * 2.9f
    val baseY = ey - 3.25f - raise * 1.35f
    val innerY = baseY - sad * 0.9f
    val outerY = baseY + 0.35f + sad * 0.35f
    val archY = baseY - 0.85f - raise * 0.5f
    val brow = Path().apply {
        moveV(m, innerX, innerY)
        quadV(m, ex, archY, outerX, outerY)
    }
    drawPath(brow, color = Color(0xFF2A1B1D), style = Stroke(width = m.len(0.85f), cap = StrokeCap.Round))
    drawPath(brow, color = Color(0xFF4A2F2C).copy(alpha = 0.65f), style = Stroke(width = m.len(0.4f), cap = StrokeCap.Round))
}

private fun DrawScope.drawLips(
    m: VM,
    mx: Float,
    my: Float,
    emotion: LisaAvatarEmotionState,
    lip: LisaLipSyncFrame,
) {
    val mouthOpen = lip.mouthOpen.coerceIn(0f, 1f)
    val smile = emotion.mouthSmile.coerceIn(-1f, 1f)
    val round = max(lip.mouthRound, emotion.mouthRound).coerceIn(0f, 1f)
    val halfW = (2.8f + 1.05f * max(0f, smile) - 0.9f * round - 0.5f * max(0f, -smile))
        .coerceIn(1.5f, 4.4f)
    val cornerLift = 1.15f * smile + 0.12f * round
    val cy = my + 0.35f * lip.jawDrop
    val cornerY = cy - cornerLift
    val openH = (mouthOpen * (3.2f - 1.35f * round) + 0.10f * max(0f, smile)).coerceIn(0f, 3.4f)
    val innerTopY = cy - 0.15f
    val innerBotY = innerTopY + openH
    val open = openH > 0.3f

    if (open) {
        // Inner mouth cavity.
        val inner = Path().apply {
            moveV(m, mx - halfW, cornerY)
            cubicV(m, mx - halfW * 0.62f, innerTopY + 0.35f, mx - halfW * 0.22f, innerTopY - 0.12f, mx, innerTopY - 0.05f)
            cubicV(m, mx + halfW * 0.22f, innerTopY - 0.12f, mx + halfW * 0.62f, innerTopY + 0.35f, mx + halfW, cornerY)
            cubicV(m, mx + halfW * 0.62f, innerBotY - 0.15f, mx + halfW * 0.25f, innerBotY + 0.10f, mx, innerBotY + 0.08f)
            cubicV(m, mx - halfW * 0.25f, innerBotY + 0.10f, mx - halfW * 0.62f, innerBotY - 0.15f, mx - halfW, cornerY)
            close()
        }
        drawPath(inner, color = Color(0xFF45131E))
        // Tongue.
        if (openH > 1.1f) {
            drawOval(
                color = Color(0xFFC95C6E),
                topLeft = m.pt(mx - halfW * 0.42f, innerBotY - openH * 0.46f),
                size = Size(m.len(halfW * 0.84f), m.len(openH * 0.42f)),
            )
        }
        // Upper teeth strip.
        if (openH > 0.75f) {
            val teeth = Path().apply {
                moveV(m, mx - halfW * 0.60f, innerTopY + 0.34f)
                cubicV(m, mx - halfW * 0.30f, innerTopY - 0.04f, mx + halfW * 0.30f, innerTopY - 0.04f, mx + halfW * 0.60f, innerTopY + 0.34f)
                lineV(m, mx + halfW * 0.50f, innerTopY + 0.52f + 0.14f * openH)
                quadV(m, mx, innerTopY + 0.70f + 0.14f * openH, mx - halfW * 0.50f, innerTopY + 0.52f + 0.14f * openH)
                close()
            }
            drawPath(teeth, color = Color(0xFFF8F2EC).copy(alpha = 0.94f))
        }
    }

    val upThick = (1.05f + 0.22f * lip.upperLipRaise - 0.28f * round).coerceIn(0.55f, 1.3f)
    val upper = Path().apply {
        moveV(m, mx - halfW, cornerY)
        cubicV(m, mx - halfW * 0.74f, cornerY - upThick * 0.72f, mx - halfW * 0.46f, cornerY - upThick * 1.2f, mx - halfW * 0.20f, cornerY - upThick * 1.05f)
        quadV(m, mx, cornerY - upThick * 0.64f, mx + halfW * 0.20f, cornerY - upThick * 1.05f)
        cubicV(m, mx + halfW * 0.46f, cornerY - upThick * 1.2f, mx + halfW * 0.74f, cornerY - upThick * 0.72f, mx + halfW, cornerY)
        if (open) {
            cubicV(m, mx + halfW * 0.62f, innerTopY + 0.35f, mx + halfW * 0.22f, innerTopY - 0.12f, mx, innerTopY - 0.05f)
            cubicV(m, mx - halfW * 0.22f, innerTopY - 0.12f, mx - halfW * 0.62f, innerTopY + 0.35f, mx - halfW, cornerY)
        } else {
            cubicV(m, mx + halfW * 0.55f, cy + 0.16f, mx - halfW * 0.55f, cy + 0.16f, mx - halfW, cornerY)
        }
        close()
    }
    drawPath(
        path = upper,
        brush = Brush.verticalGradient(
            colors = listOf(AvLipLight, AvLip, AvLipDark),
            startY = m.py(cornerY - upThick),
            endY = m.py(cy + 0.2f),
        ),
    )

    val lowerBulge = (2.05f - 0.5f * round + 0.30f * max(0f, smile) - 0.16f * lip.jawDrop).coerceIn(1.15f, 2.5f)
    val lower = Path().apply {
        moveV(m, mx - halfW, cornerY)
        if (open) {
            cubicV(m, mx - halfW * 0.62f, innerBotY - 0.15f, mx - halfW * 0.25f, innerBotY + 0.10f, mx, innerBotY + 0.08f)
            cubicV(m, mx + halfW * 0.25f, innerBotY + 0.10f, mx + halfW * 0.62f, innerBotY - 0.15f, mx + halfW, cornerY)
        } else {
            cubicV(m, mx - halfW * 0.55f, cy + 0.10f, mx + halfW * 0.55f, cy + 0.10f, mx + halfW, cornerY)
        }
        cubicV(m, mx + halfW * 0.60f, cy + lowerBulge * 0.88f, mx + halfW * 0.24f, cy + lowerBulge, mx, cy + lowerBulge)
        cubicV(m, mx - halfW * 0.24f, cy + lowerBulge, mx - halfW * 0.60f, cy + lowerBulge * 0.88f, mx - halfW, cornerY)
        close()
    }
    drawPath(
        path = lower,
        brush = Brush.verticalGradient(
            colors = listOf(AvLip, AvLipLight, AvLipDark),
            startY = m.py(if (open) innerBotY else cy),
            endY = m.py(cy + lowerBulge),
        ),
    )
    // Glossy highlight on the lower lip.
    drawOval(
        color = Color.White.copy(alpha = 0.30f),
        topLeft = m.pt(mx - halfW * 0.30f, cy + lowerBulge * 0.46f),
        size = Size(m.len(halfW * 0.55f), m.len(lowerBulge * 0.22f)),
    )
}

private fun DrawScope.drawJhumka(m: VM, x: Float, topY: Float) {
    drawCircle(color = AvGoldDeep, radius = m.len(0.78f), center = m.pt(x, topY))
    drawCircle(color = AvGoldLight, radius = m.len(0.55f), center = m.pt(x, topY))
    val bell = Path().apply {
        moveV(m, x - 0.55f, topY + 0.65f)
        lineV(m, x - 2.0f, topY + 3.0f)
        quadV(m, x, topY + 3.9f, x + 2.0f, topY + 3.0f)
        lineV(m, x + 0.55f, topY + 0.65f)
        close()
    }
    drawPath(
        path = bell,
        brush = Brush.verticalGradient(
            colors = listOf(AvGoldLight, AvGold, AvGoldDeep),
            startY = m.py(topY),
            endY = m.py(topY + 3.9f),
        ),
    )
    drawCircle(color = AvBlue, radius = m.len(0.45f), center = m.pt(x, topY + 2.1f))
    listOf(-1.45f, -0.5f, 0.5f, 1.45f).forEach { bx ->
        drawCircle(color = AvGoldLight, radius = m.len(0.34f), center = m.pt(x + bx, topY + 4.25f))
    }
}

private fun DrawScope.drawHeadBack(
    m: VM,
    pose: LisaAvatarPose,
    torsoShift: Float,
    sideShift: Float,
    sway: Float,
) {
    val hc = 50f + sideShift
    val ty = torsoShift + pose.headNodDeg * 0.07f
    rotate(degrees = pose.headTiltDeg, pivot = m.pt(hc, 41f + torsoShift)) {
        // Blue-gold dupatta veil over the head (seen from behind).
        val veil = Path().apply {
            moveV(m, hc, 9.4f + ty)
            quadV(m, hc - 10.4f, 10.6f + ty, hc - 13.4f, 22f + ty)
            cubicV(m, hc - 15.4f, 31f + ty, hc - 15.0f, 43f + ty, hc - 13.6f, 53f + ty)
            quadV(m, hc, 57f + ty, hc + 13.6f, 53f + ty)
            cubicV(m, hc + 15.0f, 43f + ty, hc + 15.4f, 31f + ty, hc + 13.4f, 22f + ty)
            quadV(m, hc + 10.4f, 10.6f + ty, hc, 9.4f + ty)
            close()
        }
        drawPath(
            path = veil,
            brush = Brush.verticalGradient(
                colors = listOf(
                    AvBlueLight.copy(alpha = 0.62f),
                    AvGold.copy(alpha = 0.38f),
                    AvBlueSky.copy(alpha = 0.52f),
                ),
                startY = m.py(9f + ty),
                endY = m.py(57f + ty),
            ),
        )
        drawPath(veil, color = AvGoldLight.copy(alpha = 0.82f), style = Stroke(width = m.len(0.7f)))
        listOf(-1f, 1f).forEach { sign ->
            val border = Path().apply {
                moveV(m, hc + sign * 11.4f, 16.0f + ty)
                cubicV(m, hc + sign * 13.2f, 26f + ty, hc + sign * 13.0f, 40f + ty, hc + sign * 11.8f, 52f + ty)
            }
            drawPath(border, color = AvGoldLight.copy(alpha = 0.72f), style = Stroke(width = m.len(0.55f), cap = StrokeCap.Round))
        }

        // Back hair mass.
        val hair = Path().apply {
            moveV(m, hc, 11.8f + ty)
            cubicV(m, hc + 8.6f, 11.8f + ty, hc + 11.6f, 19f + ty, hc + 11.3f, 29f + ty)
            cubicV(m, hc + 11.2f, 38f + ty, hc + 11.0f, 47f + ty, hc + 9.8f + sway, 52f + ty)
            cubicV(m, hc + 6f, 54f + ty, hc - 6f, 54f + ty, hc - 9.8f + sway, 52f + ty)
            cubicV(m, hc - 11.0f, 47f + ty, hc - 11.2f, 38f + ty, hc - 11.3f, 29f + ty)
            cubicV(m, hc - 11.6f, 19f + ty, hc - 8.6f, 11.8f + ty, hc, 11.8f + ty)
            close()
        }
        drawPath(
            path = hair,
            brush = Brush.verticalGradient(
                colors = listOf(AvHairMid, AvHairDark, AvHairDark),
                startY = m.py(11f + ty),
                endY = m.py(54f + ty),
            ),
        )
        listOf(-7f, -3.5f, 3.5f, 7f).forEach { dx ->
            val strand = Path().apply {
                moveV(m, hc + dx, 15f + ty)
                cubicV(m, hc + dx * 1.25f, 24f + ty, hc + dx * 1.3f, 38f + ty, hc + dx * 0.9f + sway, 51f + ty)
            }
            drawPath(strand, color = AvHairLight.copy(alpha = 0.32f), style = Stroke(width = m.len(0.5f), cap = StrokeCap.Round))
        }

        // Low bun (juda) with gajra flowers.
        val bunY = 35.5f + ty
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AvHairMid, AvHairDark),
                center = m.pt(hc - 1.5f, bunY - 1.5f),
                radius = m.len(9f),
            ),
            radius = m.len(7.6f),
            center = m.pt(hc, bunY),
        )
        drawCircle(
            color = AvHairLight.copy(alpha = 0.5f),
            radius = m.len(7.6f),
            center = m.pt(hc, bunY),
            style = Stroke(width = m.len(0.6f)),
        )
        listOf(-3.2f, 0f, 3.2f).forEachIndexed { index, inset ->
            val r = 7.0f - inset
            drawArc(
                color = AvHairLight.copy(alpha = 0.55f),
                startAngle = 200f + index * 40f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = m.pt(hc - r, bunY - r * 0.9f + inset * 0.2f),
                size = Size(m.len(r * 2f), m.len(r * 1.8f)),
                style = Stroke(width = m.len(0.55f), cap = StrokeCap.Round),
            )
        }
        for (i in 0 until 14) {
            val angle = i * (2.0 * PI / 14.0)
            val fx = hc + cos(angle).toFloat() * 8.7f
            val fy = bunY + sin(angle).toFloat() * 7.9f
            drawCircle(color = Color(0xFFFFF6E4), radius = m.len(0.95f), center = m.pt(fx, fy))
            drawCircle(color = AvGold, radius = m.len(0.4f), center = m.pt(fx, fy))
        }
        drawCircle(color = AvGoldDeep, radius = m.len(1.5f), center = m.pt(hc, bunY))
        drawCircle(color = AvGoldLight, radius = m.len(1.1f), center = m.pt(hc, bunY))
        drawCircle(color = AvBlue, radius = m.len(0.6f), center = m.pt(hc, bunY))
        // Hanging gold bead drop from the bun.
        listOf(8.8f, 10.4f, 12.0f).forEachIndexed { index, dy ->
            drawLine(
                color = AvGoldDeep,
                start = m.pt(hc, bunY + 7.2f + (dy - 8.8f) * 0.6f),
                end = m.pt(hc, bunY + dy),
                strokeWidth = m.len(0.45f),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = if (index == 2) AvBlueLight else AvGold,
                radius = m.len(if (index == 2) 0.75f else 0.6f),
                center = m.pt(hc, bunY + dy + 0.6f),
            )
        }
    }
}
