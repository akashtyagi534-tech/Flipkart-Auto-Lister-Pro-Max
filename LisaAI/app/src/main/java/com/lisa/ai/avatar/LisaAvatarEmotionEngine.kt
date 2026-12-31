package com.lisa.ai.avatar

import com.lisa.ai.motion.LisaMotionMode

enum class LisaAvatarExpression {
    NEUTRAL,
    SMILE,
    HAPPY,
    LAUGH,
    BANTER,
    THINK,
    LISTENING,
    SAD,
    SURPRISED,
    EXPLAINING,
    GREETING,
    GOODBYE,
    MUSIC,
}

data class LisaAvatarEmotionState(
    val expression: LisaAvatarExpression = LisaAvatarExpression.NEUTRAL,
    val smile: Float = 0.15f,
    val browRaise: Float = 0f,
    val eyeSquint: Float = 0f,
    val eyeWide: Float = 0f,
    val mouthSmile: Float = 0.12f,
    val mouthRound: Float = 0f,
    val headTilt: Float = 0.02f,
    val headDown: Float = 0f,
    val bodyEnergy: Float = 0.25f,
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val label: String = "Calm",
)

data class LisaVoiceStyle(
    val pitchScale: Float = 1f,
    val rateScale: Float = 1f,
)

/**
 * Offline emotion engine: maps conversation text and voice state to facial expression weights.
 * Pure Kotlin so it can be unit-tested and driven without any network call.
 */
object LisaAvatarEmotionEngine {

    private val laughKeys = listOf("haha", "hehe", "hihi", "lol", "joke", "funny", "majak", "mazak", "hasi", "laugh", "😂", "🤣")
    private val goodbyeKeys = listOf("bye", "goodbye", "tata", "alvida", "phir milte", "chalta hu", "chalte hain")
    private val greetingKeys = listOf("namaste", "namaskar", "hello", "hi lisa", "hey lisa", "good morning", "subah bakhair", "🙏", "👋")
    private val sadKeys = listOf(
        "sad", "dukh", "dukhi", "udaas", "udas", "rona", "afsos", "bad news", "pareshan",
        "tumhare saath", "tumhara saath", "main hoon na", "saath hoon", "😢", "😞",
    )
    private val banterKeys = listOf(
        "jealous", "naraz", "naraaz", "nakhre", "uff", "उफ़", "haww", "shararat", "शरारत",
        "नाराज", "attitude", "भैया", "bhaiya", "hmmph", "hmph", "pout", "जलन", "jal rahi",
    )
    private val surpriseKeys = listOf("wow", "surprise", "hairan", "shock", "amazing", "kya baat", "sacchi", "really", "😮", "😲")
    private val musicKeys = listOf("music", "gaana", "gana", "song", "sangeet", "dhun", "beat", "🎵", "🎶")
    private val happyKeys = listOf("khush", "happy", "great", "badhiya", "shandar", "awesome", "congrats", "mubarak", "party", "celebrate", "mast", "😊", "😀")
    private val thinkKeys = listOf("socho", "think", "shayad", "maybe", "hmm", "dekhte hain", "soch rahi")

    fun detectExpression(text: String): LisaAvatarExpression {
        val q = text.lowercase()
        if (q.isBlank()) return LisaAvatarExpression.NEUTRAL
        fun has(keys: List<String>) = keys.any { q.contains(it) }
        return when {
            has(laughKeys) -> LisaAvatarExpression.LAUGH
            has(banterKeys) -> LisaAvatarExpression.BANTER
            has(goodbyeKeys) -> LisaAvatarExpression.GOODBYE
            has(greetingKeys) -> LisaAvatarExpression.GREETING
            has(sadKeys) -> LisaAvatarExpression.SAD
            has(surpriseKeys) -> LisaAvatarExpression.SURPRISED
            has(musicKeys) -> LisaAvatarExpression.MUSIC
            has(happyKeys) -> LisaAvatarExpression.HAPPY
            has(thinkKeys) -> LisaAvatarExpression.THINK
            q.length > 80 -> LisaAvatarExpression.EXPLAINING
            else -> LisaAvatarExpression.SMILE
        }
    }

    fun resolve(
        userInput: String,
        assistantReply: String,
        isListening: Boolean,
        isSpeaking: Boolean,
        isThinking: Boolean,
        hasPendingConfirmation: Boolean,
        activeMotion: LisaMotionMode = LisaMotionMode.IDLE,
        activeExpression: LisaAvatarExpression? = null,
    ): LisaAvatarEmotionState {
        val motionExpression = expressionForMotion(activeMotion, userInput, assistantReply)
        if (motionExpression != null) return stateFor(motionExpression)
        if (hasPendingConfirmation) return stateFor(LisaAvatarExpression.SURPRISED)
        if (isListening) return stateFor(LisaAvatarExpression.LISTENING)
        if (isSpeaking) {
            val detected = detectExpression(assistantReply)
            return stateFor(
                if (detected == LisaAvatarExpression.NEUTRAL) LisaAvatarExpression.SMILE else detected,
            )
        }
        if (isThinking) return stateFor(LisaAvatarExpression.THINK)
        activeExpression?.let { if (it != LisaAvatarExpression.NEUTRAL) return stateFor(it) }
        val fromReply = detectExpression(assistantReply)
        if (fromReply != LisaAvatarExpression.NEUTRAL) return stateFor(fromReply)
        return stateFor(detectExpression(userInput))
    }

    fun voiceStyle(expression: LisaAvatarExpression): LisaVoiceStyle = when (expression) {
        LisaAvatarExpression.LAUGH -> LisaVoiceStyle(1.08f, 1.06f)
        LisaAvatarExpression.BANTER -> LisaVoiceStyle(1.10f, 1.05f)
        LisaAvatarExpression.HAPPY, LisaAvatarExpression.SMILE, LisaAvatarExpression.GREETING ->
            LisaVoiceStyle(1.05f, 1.02f)
        LisaAvatarExpression.MUSIC -> LisaVoiceStyle(1.06f, 1.04f)
        LisaAvatarExpression.SAD -> LisaVoiceStyle(0.92f, 0.90f)
        LisaAvatarExpression.THINK -> LisaVoiceStyle(0.98f, 0.95f)
        LisaAvatarExpression.SURPRISED -> LisaVoiceStyle(1.10f, 1.03f)
        else -> LisaVoiceStyle(1f, 1f)
    }

    fun stateFor(expression: LisaAvatarExpression): LisaAvatarEmotionState = when (expression) {
        LisaAvatarExpression.NEUTRAL -> LisaAvatarEmotionState(
            expression = expression, smile = 0.12f, mouthSmile = 0.10f, label = "Shaant",
        )
        LisaAvatarExpression.SMILE -> LisaAvatarEmotionState(
            expression = expression, smile = 0.65f, mouthSmile = 0.55f, browRaise = 0.10f,
            eyeSquint = 0.10f, headTilt = 0.06f, bodyEnergy = 0.35f, label = "Smile",
        )
        LisaAvatarExpression.HAPPY -> LisaAvatarEmotionState(
            expression = expression, smile = 0.90f, mouthSmile = 0.85f, browRaise = 0.20f,
            eyeSquint = 0.20f, eyeWide = 0.05f, headTilt = 0.05f, bodyEnergy = 0.60f, label = "Khush",
        )
        LisaAvatarExpression.LAUGH -> LisaAvatarEmotionState(
            expression = expression, smile = 1f, mouthSmile = 1f, browRaise = 0.25f,
            eyeSquint = 0.55f, headTilt = 0.08f, bodyEnergy = 0.75f, label = "Hasi",
        )
        LisaAvatarExpression.BANTER -> LisaAvatarEmotionState(
            expression = expression, smile = 0.50f, mouthSmile = 0.55f, browRaise = 0.42f,
            eyeSquint = 0.22f, eyeWide = 0.06f, headTilt = 0.12f, bodyEnergy = 0.65f,
            gazeX = 0.35f, label = "Nakhre",
        )
        LisaAvatarExpression.THINK -> LisaAvatarEmotionState(
            expression = expression, smile = 0.05f, mouthSmile = 0.05f, browRaise = 0.15f,
            eyeSquint = 0.05f, eyeWide = 0.05f, headTilt = 0.10f, gazeX = -0.45f, gazeY = -0.50f,
            bodyEnergy = 0.30f, label = "Soch me",
        )
        LisaAvatarExpression.LISTENING -> LisaAvatarEmotionState(
            expression = expression, smile = 0.30f, mouthSmile = 0.25f, browRaise = 0.12f,
            eyeWide = 0.12f, headTilt = 0.07f, bodyEnergy = 0.45f, label = "Sun rahi hoon",
        )
        LisaAvatarExpression.SAD -> LisaAvatarEmotionState(
            expression = expression, smile = 0f, mouthSmile = -0.70f, browRaise = 0.05f,
            eyeSquint = 0.10f, headTilt = -0.08f, headDown = 0.35f, gazeY = 0.65f,
            bodyEnergy = 0.12f, label = "Udaas",
        )
        LisaAvatarExpression.SURPRISED -> LisaAvatarEmotionState(
            expression = expression, smile = 0.10f, mouthSmile = 0.10f, browRaise = 0.85f,
            eyeWide = 0.70f, mouthRound = 0.70f, headTilt = -0.02f, bodyEnergy = 0.65f,
            label = "Hairaan",
        )
        LisaAvatarExpression.EXPLAINING -> LisaAvatarEmotionState(
            expression = expression, smile = 0.40f, mouthSmile = 0.32f, browRaise = 0.25f,
            eyeWide = 0.08f, headTilt = 0.04f, bodyEnergy = 0.55f, label = "Samjha rahi hoon",
        )
        LisaAvatarExpression.GREETING -> LisaAvatarEmotionState(
            expression = expression, smile = 0.80f, mouthSmile = 0.75f, browRaise = 0.22f,
            eyeSquint = 0.10f, headTilt = 0.07f, bodyEnergy = 0.55f, label = "Namaste",
        )
        LisaAvatarExpression.GOODBYE -> LisaAvatarEmotionState(
            expression = expression, smile = 0.55f, mouthSmile = 0.50f, browRaise = 0.10f,
            headTilt = 0.08f, bodyEnergy = 0.45f, label = "Bye",
        )
        LisaAvatarExpression.MUSIC -> LisaAvatarEmotionState(
            expression = expression, smile = 0.85f, mouthSmile = 0.80f, browRaise = 0.20f,
            eyeSquint = 0.25f, headTilt = 0.06f, bodyEnergy = 0.80f, label = "Dance mood",
        )
    }

    private fun expressionForMotion(
        mode: LisaMotionMode,
        userInput: String,
        assistantReply: String,
    ): LisaAvatarExpression? = when (mode) {
        LisaMotionMode.WAVE -> {
            val text = "$userInput $assistantReply".lowercase()
            if (goodbyeKeys.any { text.contains(it) }) LisaAvatarExpression.GOODBYE
            else LisaAvatarExpression.GREETING
        }
        LisaMotionMode.NAMASTE -> LisaAvatarExpression.GREETING
        LisaMotionMode.SMILE, LisaMotionMode.HAPPY -> LisaAvatarExpression.HAPPY
        LisaMotionMode.LAUGH -> LisaAvatarExpression.LAUGH
        LisaMotionMode.THINK -> LisaAvatarExpression.THINK
        LisaMotionMode.EXPLAIN -> LisaAvatarExpression.EXPLAINING
        LisaMotionMode.SAD -> LisaAvatarExpression.SAD
        LisaMotionMode.SURPRISED -> LisaAvatarExpression.SURPRISED
        LisaMotionMode.DANCE -> LisaAvatarExpression.MUSIC
        else -> null
    }
}
