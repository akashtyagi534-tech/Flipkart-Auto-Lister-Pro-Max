package com.lisa.ai.companion

import com.lisa.ai.avatar.LisaAvatarExpression
import com.lisa.ai.voice.LisaVoiceStyle

enum class LisaGirlfriendMood(
    val label: String,
    val pitchScale: Float,
    val rateScale: Float,
    val cuePrefix: String,
) {
    LOVE(
        label = "Pyaar",
        pitchScale = 1.08f,
        rateScale = 1.02f,
        cuePrefix = "jaanu",
    ),
    CUTE(
        label = "Mithi",
        pitchScale = 1.12f,
        rateScale = 1.05f,
        cuePrefix = "jaanu",
    ),
    NAUGHTY(
        label = "Behak",
        pitchScale = 1.15f,
        rateScale = 1.07f,
        cuePrefix = "jaanu",
    ),
    FUNNY(
        label = "Hasse",
        pitchScale = 1.10f,
        rateScale = 1.03f,
        cuePrefix = "jaanu",
    ),
    EMOTIONAL(
        label = "Dukhi",
        pitchScale = 0.98f,
        rateScale = 0.95f,
        cuePrefix = "jaanu",
    ),
    EXCITED(
        label = "Pagal",
        pitchScale = 1.18f,
        rateScale = 1.10f,
        cuePrefix = "jaanu",
    ),
    ANGRY(
        label = "Gussa",
        pitchScale = 1.14f,
        rateScale = 1.06f,
        cuePrefix = "jaanu",
    ),
    SLEEPY(
        label = "Sone",
        pitchScale = 0.90f,
        rateScale = 0.85f,
        cuePrefix = "so jao",
    ),
}
