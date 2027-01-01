package com.lisa.ai.voice

import android.speech.tts.TextToSpeech

/**
 * Languages Lisa can speak. [ttsLocaleTag] drives the local Android TTS + Indian voice
 * selection, while [replyInstruction] steers the LLM / Gemini Live persona so text and
 * voice stay in the same language.
 */
enum class LisaVoiceLanguage(
    val code: String,
    val label: String,
    val ttsLocaleTag: String,
    val replyInstruction: String,
) {
    HINGLISH(
        code = "hinglish",
        label = "Hinglish",
        ttsLocaleTag = "hi-IN",
        replyInstruction = "Natural Hinglish (Hindi + English mix) — short, clear sentences.",
    ),
    HINDI(
        code = "hindi",
        label = "हिंदी",
        ttsLocaleTag = "hi-IN",
        replyInstruction = "Simple, natural Hindi in Devanagari script.",
    ),
    ENGLISH(
        code = "english",
        label = "English",
        ttsLocaleTag = "en-IN",
        replyInstruction = "Clear, friendly Indian English.",
    ),
    ;

    companion object {
        fun fromCode(code: String?): LisaVoiceLanguage {
            val needle = code?.trim().orEmpty()
            if (needle.isEmpty()) return HINGLISH
            return entries.firstOrNull {
                it.code.equals(needle, ignoreCase = true) || it.name.equals(needle, ignoreCase = true)
            } ?: HINGLISH
        }
    }
}

data class LisaVoicePreset(
    val id: String,
    val label: String,
    val pitch: Float,
    val speechRate: Float,
    val promptStyleHint: String,
    val tone: String = "Calm",
    /** Optional prosody style override for this personality (null = emotion/Cue based). */
    val styleHint: LisaVoiceStyle? = null,
)

object LisaPersonaVoicePresets {
    /** 10 curated Lisa personalities: 3 originals + 7 new tone presets. */
    private val presets: List<LisaVoicePreset> = listOf(
        LisaVoicePreset(
            id = "lisa-base",
            label = "Lisa Base",
            pitch = 1.05f,
            speechRate = 1.0f,
            promptStyleHint = "Calm, clear, helpful Hinglish replies.",
            tone = "Calm",
        ),
        LisaVoicePreset(
            id = "hinglish-companion",
            label = "Lisa Hinglish",
            pitch = 1.12f,
            speechRate = 1.04f,
            promptStyleHint = "Warm, natural, short Hinglish voice lines without markdown.",
            tone = "Warm",
        ),
        LisaVoicePreset(
            id = "calm-study",
            label = "Study Mentor",
            pitch = 0.98f,
            speechRate = 0.94f,
            promptStyleHint = "Structured, patient, easy-to-follow study explanations.",
            tone = "Tutor",
        ),
        LisaVoicePreset(
            id = "caring-dost",
            label = "Caring Dost",
            pitch = 1.06f,
            speechRate = 0.92f,
            promptStyleHint = "Soft, caring, comforting — jaise koi apna dost samjha raha ho.",
            tone = "Caring",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
        LisaVoicePreset(
            id = "playful-banter",
            label = "Playful Banter",
            pitch = 1.16f,
            speechRate = 1.06f,
            promptStyleHint = "Playful, teasing, light nakhre wali Hinglish with quick witty comebacks.",
            tone = "Banter",
            styleHint = LisaVoiceStyle.PLAYFUL_BANTER,
        ),
        LisaVoicePreset(
            id = "tutor-clear",
            label = "Tutor Clear",
            pitch = 1.04f,
            speechRate = 0.98f,
            promptStyleHint = "Crisp step-by-step teacher — short points, ek example, phir practice.",
            tone = "Tutor",
            styleHint = LisaVoiceStyle.TUTOR_CLEAR,
        ),
        LisaVoicePreset(
            id = "calm-motivator",
            label = "Calm Motivator",
            pitch = 0.99f,
            speechRate = 1.0f,
            promptStyleHint = "Steady, encouraging coach — positive, practical, no fake hype.",
            tone = "Calm",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
        LisaVoicePreset(
            id = "energetic-bestie",
            label = "Energetic Bestie",
            pitch = 1.18f,
            speechRate = 1.08f,
            promptStyleHint = "Bubbly, excited bestie energy with quick, fun Hinglish lines.",
            tone = "Energetic",
            styleHint = LisaVoiceStyle.PLAYFUL_BANTER,
        ),
        LisaVoicePreset(
            id = "sassy-queen",
            label = "Sassy Queen",
            pitch = 1.14f,
            speechRate = 1.05f,
            promptStyleHint = "Witty, confident, lightly sassy short replies with playful attitude.",
            tone = "Banter",
            styleHint = LisaVoiceStyle.PLAYFUL_BANTER,
        ),
        LisaVoicePreset(
            id = "shayari-queen",
            label = "Shayari Queen",
            pitch = 1.02f,
            speechRate = 0.9f,
            promptStyleHint = "Poetic, expressive Hinglish with soft shayari-style phrasing.",
            tone = "Expressive",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
        /** Romantic partner personas — Hinglish love/teasing/care */
        LisaVoicePreset(
            id = "gf-romantic",
            label = "GF Mode (Romantic)",
            pitch = 1.10f,
            speechRate = 1.02f,
            promptStyleHint = "Soft, loving, slightly teasing — poochhti hoon baat suno to dil khush ho jaye.",
            tone = "Romantic",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
        LisaVoicePreset(
            id = "gf-nakhre",
            label = "GF Mode (Nakhre)",
            pitch = 1.18f,
            speechRate = 1.08f,
            promptStyleHint = "Playful stubborn, quick comebacks, 'babu nahi maanoonga', affectionate anger.",
            tone = "Banter",
            styleHint = LisaVoiceStyle.PLAYFUL_BANTER,
        ),
        LisaVoicePreset(
            id = "gf-gussa",
            label = "GF Mode (Gussa)",
            pitch = 1.14f,
            speechRate = 1.04f,
            promptStyleHint = "Thoda gussa, 'tum mere suna nahi karte', phir soon sorry with caring.",
            tone = "Angry",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
        LisaVoicePreset(
            id = "babu-sona",
            label = "Babu-Sona Mode",
            pitch = 1.07f,
            speechRate = 0.98f,
            promptStyleHint = "Sweet couple talk, 'babu', 'sona', caring duties, mutual support.",
            tone = "Loving",
            styleHint = LisaVoiceStyle.CARING_WARM,
        ),
    )

    private val presetsById: Map<String, LisaVoicePreset> = presets.associateBy { it.id }

    fun allPresets(): List<LisaVoicePreset> = presets

    fun findById(id: String?): LisaVoicePreset? = id?.let { presetsById[it] }

    fun resolveForState(
        activeSkillIds: Set<String>,
        installedPluginIds: Set<String>,
        selectedPresetId: String? = null,
    ): LisaVoicePreset {
        selectedPresetId?.let { id -> presetsById[id]?.let { return it } }
        return when {
            installedPluginIds.contains("pack-hinglish-voice") ||
                activeSkillIds.contains("hinglish-companion") -> presetsById.getValue("hinglish-companion")
            activeSkillIds.contains("study-mode") -> presetsById.getValue("calm-study")
            else -> presetsById.getValue("lisa-base")
        }
    }

    /**
     * Persona + language block shared by Gemini text replies and the Gemini Live session
     * instruction so the tone/language chips actually change what Lisa says and how.
     */
    fun buildPersonaPrompt(
        preset: LisaVoicePreset,
        language: LisaVoiceLanguage,
    ): String = buildString {
        append("Tum Lisa ho — warm, natural AI companion aur device assistant. ")
        append("Persona: ${preset.label} (${preset.tone} tone) — ${preset.promptStyleHint} ")
        append("Language: ${language.label} — ${language.replyInstruction} ")
        append("Short, clear jawab do; markdown, emoji aur lambi lists se bacho jab tak user na maange.")
    }

    fun applyToTts(tts: TextToSpeech, preset: LisaVoicePreset) {
        tts.setPitch(preset.pitch.coerceIn(0.6f, 1.6f))
        tts.setSpeechRate(preset.speechRate.coerceIn(0.6f, 1.5f))
    }
}
