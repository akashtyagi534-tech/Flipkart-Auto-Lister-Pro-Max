package com.lisa.ai.core

import com.lisa.ai.skills.LisaHubCatalogPrompt

enum class LisaExecutionMode {
    OFFLINE_DEVICE,
    OFFLINE_CATALOG,
    OFFLINE_NO_INTERNET_FALLBACK,
    ONLINE_GEMINI,
}

object LisaOfflineOnlineGate {

    private val offlineHints = listOf(
        "torch", "टॉर्च", "flashlight", "wifi", "bluetooth", "volume", "brightness",
        "open ", "खोलो", "alarm", "timer", "call ", "कॉल", "whatsapp", "youtube",
        "back", "पीछे", "home", "होम", "screenshot", "स्क्रीनशॉट",
    )

    fun decide(
        userInput: String,
        isOnline: Boolean,
    ): LisaExecutionMode {
        val q = userInput.trim().lowercase()
        if (LisaHubCatalogPrompt.isCatalogQuery(q)) return LisaExecutionMode.OFFLINE_CATALOG
        if (offlineHints.any { q.contains(it) }) return LisaExecutionMode.OFFLINE_DEVICE
        return if (isOnline) {
            LisaExecutionMode.ONLINE_GEMINI
        } else {
            LisaExecutionMode.OFFLINE_NO_INTERNET_FALLBACK
        }
    }

    fun buildOfflineCatalogReply(
        skillIds: List<String>,
        pluginIds: List<String>,
    ): String = buildString {
        appendLine("Offline cached catalog:")
        appendLine("Skills (${skillIds.size}): ${skillIds.joinToString(", ")}")
        appendLine("Plugins (${pluginIds.size}): ${pluginIds.joinToString(", ")}")
    }.trim()

    fun buildNoInternetReply(): String =
        "Abhi internet band hai. Torch, app open, call, WhatsApp, alarm, aur cached skills/plugins list offline chalenge. Gemini chat ke liye net ON karo."
}
