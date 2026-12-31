package com.lisa.ai.motion

enum class LisaMotionMode {
    IDLE,
    LISTENING,
    SPEAKING,
    TURN_LEFT,
    TURN_RIGHT,
    NOD,
    DANCE
}

data class LisaMotionState(
    val mode: LisaMotionMode = LisaMotionMode.IDLE,
    val danceEnabled: Boolean = false,
    val yawDegrees: Float = 0f,
    val energy: Float = 0.2f
)

object LisaMotionRouter {
    fun resolveCommand(
        rawInput: String,
        current: LisaMotionState,
        isListening: Boolean,
        isSpeaking: Boolean
    ): LisaMotionState {
        val q = rawInput.trim().lowercase()
        return when {
            q.contains("stop dance") || q.contains("dance band") || q.contains("ruko") ->
                current.copy(
                    mode = baseVoiceMode(isListening, isSpeaking),
                    danceEnabled = false,
                    yawDegrees = 0f
                )
            q.contains("dance") || q.contains("nach") || q.contains("naach") ->
                current.copy(
                    mode = LisaMotionMode.DANCE,
                    danceEnabled = true,
                    energy = 1f
                )
            q.contains("turn left") || q.contains("left ghum") || q.contains("baaye") ->
                current.copy(
                    mode = LisaMotionMode.TURN_LEFT,
                    yawDegrees = -28f,
                    energy = 0.65f
                )
            q.contains("turn right") || q.contains("right ghum") || q.contains("daaye") ->
                current.copy(
                    mode = LisaMotionMode.TURN_RIGHT,
                    yawDegrees = 28f,
                    energy = 0.65f
                )
            q.contains("nod") || q.contains("haan bolo") ->
                current.copy(
                    mode = LisaMotionMode.NOD,
                    yawDegrees = 0f,
                    energy = 0.55f
                )
            current.danceEnabled ->
                current.copy(mode = LisaMotionMode.DANCE, energy = 0.9f)
            else ->
                current.copy(
                    mode = baseVoiceMode(isListening, isSpeaking),
                    yawDegrees = 0f,
                    energy = if (isSpeaking) 0.85f else if (isListening) 0.65f else 0.2f
                )
        }
    }

    private fun baseVoiceMode(isListening: Boolean, isSpeaking: Boolean): LisaMotionMode = when {
        isSpeaking -> LisaMotionMode.SPEAKING
        isListening -> LisaMotionMode.LISTENING
        else -> LisaMotionMode.IDLE
    }
}
