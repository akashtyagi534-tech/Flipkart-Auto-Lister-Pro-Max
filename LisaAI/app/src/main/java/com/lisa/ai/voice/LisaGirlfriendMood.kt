package com.lisa.ai.voice

enum class LisaGirlfriendMood(
    val label: String,
    val pitchScale: Float,
    val rateScale: Float,
    val cuePrefix: String,
) {
    LOVE("Love", 1.03f, 0.94f, "Janu, "),
    CUTE("Cute", 1.12f, 1.02f, "Hmm, "),
    NAUGHTY("Naughty", 1.14f, 1.05f, "Achha ji, "),
    FUNNY("Funny", 1.16f, 1.08f, "Haha, "),
    EMOTIONAL("Emotional", 0.96f, 0.90f, "Suno na, "),
    EXCITED("Excited", 1.18f, 1.10f, "Arre wah, "),
    ANGRY("Angry", 1.06f, 1.02f, "Hoon, "),
    SLEEPY("Sleepy", 0.92f, 0.85f, "So jao, "),
}
