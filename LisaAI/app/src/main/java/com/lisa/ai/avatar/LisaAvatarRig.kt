package com.lisa.ai.avatar

import com.lisa.ai.motion.LisaMotionMode
import com.lisa.ai.motion.LisaMotionRouter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class LisaPoint(val x: Float, val y: Float)

data class LisaArmPose(
    val handX: Float,
    val handY: Float,
    val handAngle: Float = 0f,
)

data class LisaArmSolution(
    val elbow: LisaPoint,
    val hand: LisaPoint,
)

/** Fully resolved 2.5D pose in virtual figure units (100 wide x 140 tall, ground at y=132). */
data class LisaAvatarPose(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val yawDegrees: Float = 0f,
    val bodyLeanDeg: Float = 0f,
    val sitAmount: Float = 0f,
    val headTiltDeg: Float = 0f,
    val headYaw: Float = 0f,
    val headNodDeg: Float = 0f,
    val breath: Float = 0f,
    val blink: Float = 0f,
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val leftArm: LisaArmPose = LisaArmPose(31f, 87f),
    val rightArm: LisaArmPose = LisaArmPose(69f, 87f),
    val legStride: Float = 0f,
    val skirtSway: Float = 0f,
    val emotion: LisaAvatarEmotionState = LisaAvatarEmotionState(),
    val lipSync: LisaLipSyncFrame = LisaLipSyncFrame.Closed,
)

/**
 * Deterministic animation rig for the layered 2.5D Lisa avatar.
 * All functions are pure and frame-rate independent so they can be unit-tested.
 */
object LisaAvatarRig {

    const val LEFT_SHOULDER_X = 36f
    const val RIGHT_SHOULDER_X = 64f
    const val SHOULDER_Y = 57f
    const val UPPER_ARM_LEN = 13f
    const val FOREARM_LEN = 17f

    fun compute(
        mode: LisaMotionMode,
        seated: Boolean,
        elapsedMs: Long,
        actionElapsedMs: Long,
        energy: Float,
        emotion: LisaAvatarEmotionState,
        lipSync: LisaLipSyncFrame,
        yawDegrees: Float = 0f,
    ): LisaAvatarPose {
        val t = elapsedMs / 1000f
        val at = actionElapsedMs / 1000f
        val oneShot = LisaMotionRouter.isOneShot(mode)
        val durationMs = LisaMotionRouter.durationMs(mode).coerceAtLeast(1L)
        val progress = if (oneShot) {
            (actionElapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val wave = if (oneShot) sin(progress * PI.toFloat()).coerceAtLeast(0f) else 0f
        val smooth = smoothStep(progress)
        val breath = sin(t * 1.57f)
        val idleSway = sin(t * 1.2f)

        var offsetX = 0f
        var offsetY = breath * 0.35f
        var scale = 1f
        var yaw = yawDegrees
        var bodyLean = sin(t * 0.8f) * 0.8f
        var sit = when {
            mode == LisaMotionMode.SIT -> 1f
            mode == LisaMotionMode.STAND -> 1f - smooth
            seated -> 1f
            else -> 0f
        }
        var headTilt = sin(t * 0.55f) * 1.1f
        var headYaw = 0f
        var headNod = emotion.headDown * 14f
        var gazeX = emotion.gazeX
        var gazeY = emotion.gazeY
        var leftHand = LisaPoint(31f, 87f + breath * 0.4f)
        var rightHand = LisaPoint(69f, 87f + breath * 0.4f)
        var leftHandAngle = 0f
        var rightHandAngle = 0f
        var legStride = 0f
        var skirtSway = idleSway * 0.08f

        fun lerpHand(from: LisaPoint, toX: Float, toY: Float, amount: Float): LisaPoint =
            LisaPoint(from.x + (toX - from.x) * amount, from.y + (toY - from.y) * amount)

        when (mode) {
            LisaMotionMode.IDLE -> {
                if (sit > 0.5f) {
                    leftHand = LisaPoint(43f, 90f + breath * 0.2f)
                    rightHand = LisaPoint(57f, 90f + breath * 0.2f)
                }
                skirtSway = idleSway * 0.08f + emotion.bodyEnergy * 0.03f * idleSway
                if (emotion.expression == LisaAvatarExpression.MUSIC) {
                    headTilt += sin(t * 3.1f) * 4f
                }
                if (emotion.expression == LisaAvatarExpression.BANTER) {
                    // Playful nakhre: side glance, tilted head and a cheeky weight shift.
                    headTilt += 6.5f + sin(t * 2.2f) * 2.4f
                    gazeX = 0.42f
                    offsetX += sin(t * 1.4f) * 1.1f
                    bodyLean += sin(t * 1.1f) * 1.0f
                }
            }
            LisaMotionMode.LISTENING -> {
                headTilt += 3.2f + sin(t * 1.4f) * 1.4f
                headNod += 1.8f + sin(t * 1.9f) * 1.0f
                gazeX = 0f
                gazeY = -0.05f
                offsetY = -0.2f + breath * 0.2f
                leftHand = lerpHand(leftHand, 33f, 84f, 0.8f)
                rightHand = lerpHand(rightHand, 67f, 84f, 0.8f)
            }
            LisaMotionMode.SPEAKING -> {
                val gesture = 0.5f + 0.5f * sin(t * 3.6f)
                headTilt += sin(t * 2.3f) * 2.2f
                headNod += sin(t * 3.1f) * 2.4f
                bodyLean += sin(t * 0.9f) * 1.2f
                rightHand = LisaPoint(
                    68f + 5f * sin(t * 2.4f),
                    83f - 11f * gesture - 5f * lipSync.mouthOpen,
                )
                leftHand = LisaPoint(32f + 2f * sin(t * 1.9f), 86f - 3f * gesture)
                rightHandAngle = sin(t * 2.4f) * 6f
                skirtSway = idleSway * 0.10f
            }
            LisaMotionMode.DANCE -> {
                val beat = t * 6.2f
                offsetX = sin(beat) * 7.5f
                offsetY = -abs(sin(beat)) * 2.8f
                scale = 1f + 0.015f * sin(beat * 2f)
                yaw = yawDegrees + sin(beat * 0.5f) * 14f
                bodyLean += sin(beat) * 5f
                skirtSway = sin(beat + 0.8f) * 0.95f
                legStride = sin(beat) * 0.8f
                leftHand = LisaPoint(27f + 6f * sin(beat), 68f - 20f * ((sin(beat) + 1f) * 0.5f))
                rightHand = LisaPoint(73f + 6f * sin(beat + PI.toFloat()), 68f - 20f * ((sin(beat + PI.toFloat()) + 1f) * 0.5f))
                leftHandAngle = sin(beat) * 10f
                rightHandAngle = sin(beat + PI.toFloat()) * 10f
                headTilt += sin(beat * 0.5f) * 6f
                headYaw += sin(beat * 0.5f) * 0.3f
                gazeX = 0f
                gazeY = 0f
            }
            LisaMotionMode.WALK_FORWARD, LisaMotionMode.WALK_BACKWARD -> {
                val forward = mode == LisaMotionMode.WALK_FORWARD
                scale = if (forward) 0.94f + 0.12f * wave else 1.03f - 0.09f * wave
                offsetY = if (forward) -0.6f * wave else -1.5f * wave
                offsetX = sin(at * 4.75f) * 1.2f * wave
                legStride = sin(t * 9.5f) * 0.9f * wave
                bodyLean = (if (forward) 2f else -1.5f) * wave
                headTilt += (if (forward) -2f else 1.5f) * wave
                leftHand = LisaPoint(33f, 86f - 5f * legStride)
                rightHand = LisaPoint(67f, 86f + 5f * legStride)
                skirtSway = sin(t * 9.5f) * 0.5f * wave
            }
            LisaMotionMode.WALK_LEFT, LisaMotionMode.WALK_RIGHT -> {
                val dir = if (mode == LisaMotionMode.WALK_LEFT) -1f else 1f
                offsetX = dir * 32f * wave
                bodyLean = dir * 4f * wave
                headYaw = dir * 0.25f * wave
                yaw = dir * 10f * wave
                legStride = sin(t * 9.5f) * 0.9f * wave
                leftHand = LisaPoint(33f, 86f - 5f * legStride)
                rightHand = LisaPoint(67f, 86f + 5f * legStride)
                skirtSway = sin(t * 9.5f + 0.6f) * 0.7f * wave
            }
            LisaMotionMode.TURN_LEFT -> {
                yaw = -42f * wave
                bodyLean = -3f * wave
                headYaw = -0.25f * wave
                skirtSway = -0.3f * wave
            }
            LisaMotionMode.TURN_RIGHT -> {
                yaw = 42f * wave
                bodyLean = 3f * wave
                headYaw = 0.25f * wave
                skirtSway = 0.3f * wave
            }
            LisaMotionMode.ROTATE_360 -> {
                yaw = 360f * smooth
                offsetX = sin(progress * PI.toFloat()) * 4f
                bodyLean = sin(progress * PI.toFloat()) * 3f
                skirtSway = sin(progress * 2f * PI.toFloat()) * 0.7f
                leftHand = LisaPoint(30f, 84f)
                rightHand = LisaPoint(70f, 84f)
                headYaw = sin(progress * PI.toFloat()) * 0.2f
            }
            LisaMotionMode.WAVE -> {
                val osc = sin(at * 11f)
                rightHand = lerpHand(rightHand, 74f + 6f * osc, 36f + 2f * cos(at * 11f), wave)
                rightHandAngle = 18f * osc * wave
                headTilt += 4f * wave
                bodyLean += 2f * wave
                offsetY = -0.5f * abs(sin(at * 6f)) * wave
                gazeX = 0f
            }
            LisaMotionMode.NAMASTE -> {
                leftHand = lerpHand(leftHand, 47.5f, 63f, wave)
                rightHand = lerpHand(rightHand, 52.5f, 63f, wave)
                leftHandAngle = -12f * wave
                rightHandAngle = 12f * wave
                headNod += 10f * wave
                headTilt += 2f * wave
                bodyLean += 2f * wave
                gazeY = 0.15f * wave
            }
            LisaMotionMode.LAUGH -> {
                val shake = sin(at * 18f)
                offsetY = -1.8f * abs(shake) * wave
                headTilt += shake * 3f * wave
                headNod += (-4f + sin(at * 16f) * 2f) * wave
                bodyLean += shake * 1.2f * wave
                leftHand = lerpHand(leftHand, 44f, 76f, wave)
                rightHand = lerpHand(rightHand, 56f, 75f, wave)
                skirtSway = sin(at * 8f) * 0.2f * wave
                gazeY = 0f
            }
            LisaMotionMode.SMILE -> {
                offsetY = -0.8f * wave
                bodyLean += 1.5f * wave
                headTilt += 4f * wave
                rightHand = lerpHand(rightHand, 67f, 80f, wave)
                gazeX = 0f
            }
            LisaMotionMode.THINK -> {
                rightHand = lerpHand(rightHand, 51.5f, 48.5f, wave)
                rightHandAngle = -20f * wave
                leftHand = lerpHand(leftHand, 33f, 84f, wave)
                headTilt += (5f + sin(t * 1.8f) * 1.5f) * wave
                headYaw += -0.15f * wave
                headNod += -3f * wave
                gazeX = -0.55f * wave
                gazeY = -0.55f * wave
                bodyLean += -1f * wave
            }
            LisaMotionMode.EXPLAIN -> {
                rightHand = lerpHand(
                    rightHand,
                    72f + 6f * sin(t * 5f),
                    67f + 5f * cos(t * 5f),
                    wave,
                )
                leftHand = lerpHand(
                    leftHand,
                    28f - 5f * sin(t * 5f),
                    67f - 5f * cos(t * 5f),
                    wave,
                )
                offsetY = -0.6f * abs(sin(t * 2f)) * wave
                headNod += sin(t * 4f) * 3f * wave
                headTilt += sin(t * 2.4f) * 2.4f * wave
                rightHandAngle = sin(t * 5f) * 8f
                leftHandAngle = -sin(t * 5f) * 8f
            }
            LisaMotionMode.SIT -> {
                leftHand = LisaPoint(43f, 90f + breath * 0.2f)
                rightHand = LisaPoint(57f, 90f + breath * 0.2f)
                headTilt += sin(t * 0.7f) * 1f
                skirtSway = sin(t * 0.8f) * 0.05f
            }
            LisaMotionMode.STAND -> {
                leftHand = lerpHand(LisaPoint(43f, 90f), 31f, 87f, smooth)
                rightHand = lerpHand(LisaPoint(57f, 90f), 69f, 87f, smooth)
                offsetY = -1.2f * wave
            }
            LisaMotionMode.LOOK_AROUND -> {
                val sweep = sin(progress * 2f * PI.toFloat())
                headYaw = sweep * 0.75f * wave
                headTilt += sweep * 3f * wave
                gazeX = sweep * 0.8f * wave
                gazeY = -0.1f * wave
                bodyLean += sweep * 1.5f * wave
            }
            LisaMotionMode.LOOK_AT_USER -> {
                headYaw = 0f
                headTilt += 2.5f * wave
                gazeX = 0f
                gazeY = 0f
                offsetY = -0.5f * wave
            }
            LisaMotionMode.HAPPY -> {
                val beat = at * 7f
                offsetY = -2.4f * abs(sin(beat)) * wave
                offsetX = sin(beat) * 2f * wave
                scale = 1f + 0.02f * abs(sin(beat)) * wave
                leftHand = lerpHand(leftHand, 27f, 55f + sin(beat) * 3f, wave)
                rightHand = lerpHand(rightHand, 73f, 55f - sin(beat) * 3f, wave)
                headTilt += 4f * wave
                headNod += -2f * wave
                skirtSway = sin(beat) * 0.4f * wave
            }
            LisaMotionMode.SAD -> {
                headNod += 6f * wave
                headTilt += -2f * wave
                gazeY = 0.7f * wave + emotion.gazeY * (1f - wave)
                gazeX = 0f
                bodyLean += -1.5f * wave
                offsetY = 0.7f * wave + breath * 0.2f
                leftHand = lerpHand(leftHand, 31f, 89f, wave)
                rightHand = lerpHand(rightHand, 69f, 89f, wave)
                scale = 1f - 0.01f * wave
            }
            LisaMotionMode.SURPRISED -> {
                offsetY = -abs(sin(progress * 2f * PI.toFloat())) * 4f
                leftHand = lerpHand(leftHand, 23f, 64f, wave)
                rightHand = lerpHand(rightHand, 77f, 64f, wave)
                headTilt += -2f * wave
                scale = 1f + 0.015f * wave
            }
            LisaMotionMode.NOD -> {
                headNod += sin(progress * 2f * PI.toFloat()) * 10f
            }
        }

        return LisaAvatarPose(
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            yawDegrees = yaw,
            bodyLeanDeg = bodyLean,
            sitAmount = sit.coerceIn(0f, 1f),
            headTiltDeg = headTilt + emotion.headTilt * 10f,
            headYaw = headYaw.coerceIn(-1f, 1f),
            headNodDeg = headNod,
            breath = breath,
            blink = blinkAt(elapsedMs),
            gazeX = gazeX.coerceIn(-1f, 1f),
            gazeY = gazeY.coerceIn(-1f, 1f),
            leftArm = LisaArmPose(leftHand.x, leftHand.y, leftHandAngle),
            rightArm = LisaArmPose(rightHand.x, rightHand.y, rightHandAngle),
            legStride = legStride.coerceIn(-1f, 1f),
            skirtSway = skirtSway.coerceIn(-1f, 1f),
            emotion = emotion,
            lipSync = lipSync,
        )
    }

    fun smoothStep(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    /** Double-blink schedule: quick blink around 4s and a smaller follow-up blink. */
    fun blinkAt(elapsedMs: Long): Float {
        val cycle = elapsedMs.mod(4600L)
        val value = when (cycle) {
            in 3950L..4120L -> sin(((cycle - 3950L) / 170f) * PI.toFloat())
            in 4170L..4270L -> sin(((cycle - 4170L) / 100f) * PI.toFloat())
            else -> 0f
        }
        return (value * 0.94f).coerceIn(0f, 1f)
    }

    /**
     * Two-bone inverse kinematics in virtual figure coordinates.
     * [outwardSign] picks the elbow solution: +1 bends toward larger x (right arm),
     * -1 toward smaller x (left arm).
     */
    fun solveArm(
        shoulder: LisaPoint,
        target: LisaPoint,
        upperLen: Float = UPPER_ARM_LEN,
        foreLen: Float = FOREARM_LEN,
        outwardSign: Float = 1f,
    ): LisaArmSolution {
        val dx = target.x - shoulder.x
        val dy = target.y - shoulder.y
        val rawDist = hypot(dx, dy)
        val minReach = abs(upperLen - foreLen) + 0.25f
        val maxReach = upperLen + foreLen - 0.25f
        val dist = rawDist.coerceIn(minReach, maxReach)
        val ux = if (rawDist > 0.0001f) dx / rawDist else 0f
        val uy = if (rawDist > 0.0001f) dy / rawDist else 1f

        val a = ((upperLen * upperLen - foreLen * foreLen + dist * dist) / (2f * dist))
            .coerceIn(-upperLen, upperLen)
        val h = sqrt(max(0f, upperLen * upperLen - a * a))
        val baseX = shoulder.x + ux * a
        val baseY = shoulder.y + uy * a
        val perpX = -uy
        val perpY = ux
        val solutionA = LisaPoint(baseX + perpX * h, baseY + perpY * h)
        val solutionB = LisaPoint(baseX - perpX * h, baseY - perpY * h)
        val elbow = if (outwardSign >= 0f) {
            if (solutionA.x >= solutionB.x) solutionA else solutionB
        } else {
            if (solutionA.x <= solutionB.x) solutionA else solutionB
        }
        return LisaArmSolution(
            elbow = elbow,
            hand = LisaPoint(shoulder.x + ux * dist, shoulder.y + uy * dist),
        )
    }

    /** World-space angle of a segment, kept for renderer hand orientation. */
    fun segmentAngleDeg(from: LisaPoint, to: LisaPoint): Float {
        val deg = (atan2(to.y - from.y, to.x - from.x) * 180f / PI.toFloat())
        return deg
    }

    @Suppress("unused")
    private fun clamp01(value: Float): Float = min(1f, max(0f, value)).let { it.pow(1f) }
}
