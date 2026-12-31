package com.lisa.ai.voice

import android.speech.tts.TextToSpeech

data class LisaVoicePreset(
    val id: String,
    val label: String,
    val pitch: Float,
    val speechRate: Float,
    val promptStyleHint: String,
)

object LisaPersonaVoicePresets {
    private val presets = mapOf(
        "lisa-base" to LisaVoicePreset(
            id = "lisa-base",
            label = "Lisa Base",
            pitch = 1.05f,
            speechRate = 1.0f,
            promptStyleHint = "Calm, clear, helpful Hinglish replies.",
        ),
        "hinglish-companion" to LisaVoicePreset(
            id = "hinglish-companion",
            label = "Lisa Hinglish",
            pitch = 1.12f,
            speechRate = 1.04f,
            promptStyleHint = "Warm, natural, short Hinglish voice lines without markdown.",
        ),
        "calm-study" to LisaVoicePreset(
            id = "calm-study",
            label = "Study Mentor",
            pitch = 0.98f,
            speechRate = 0.94f,
            promptStyleHint = "Structured, patient, easy-to-follow study explanations.",
        ),
    )

    fun allPresets(): List<LisaVoicePreset> = presets.values.toList()

    fun resolveForState(
        activeSkillIds: Set<String>,
        installedPluginIds: Set<String>,
        selectedPresetId: String? = null,
    ): LisaVoicePreset {
        selectedPresetId?.let { id -> presets[id]?.let { return it } }
        return when {
            installedPluginIds.contains("pack-hinglish-voice") ||
                activeSkillIds.contains("hinglish-companion") -> presets.getValue("hinglish-companion")
            activeSkillIds.contains("study-mode") -> presets.getValue("calm-study")
            else -> presets.getValue("lisa-base")
        }
    }

    fun applyToTts(tts: TextToSpeech, preset: LisaVoicePreset) {
        tts.setPitch(preset.pitch.coerceIn(0.6f, 1.6f))
        tts.setSpeechRate(preset.speechRate.coerceIn(0.6f, 1.5f))
    }
}
