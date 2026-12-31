package com.lisa.ai.ui

enum class LisaAvatarMood {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ALERT,
}

object LisaAvatarMoodBridge {

    fun resolve(
        isListening: Boolean,
        isSpeaking: Boolean,
        isLoading: Boolean,
        hasPendingConfirmation: Boolean,
    ): LisaAvatarMood = when {
        hasPendingConfirmation -> LisaAvatarMood.ALERT
        isListening -> LisaAvatarMood.LISTENING
        isSpeaking -> LisaAvatarMood.SPEAKING
        isLoading -> LisaAvatarMood.THINKING
        else -> LisaAvatarMood.IDLE
    }

    fun statusLabel(mood: LisaAvatarMood): String = when (mood) {
        LisaAvatarMood.IDLE -> "Ready"
        LisaAvatarMood.LISTENING -> "Sun rahi hoon..."
        LisaAvatarMood.THINKING -> "Soch rahi hoon..."
        LisaAvatarMood.SPEAKING -> "Bol rahi hoon..."
        LisaAvatarMood.ALERT -> "Confirm karo"
    }
}
