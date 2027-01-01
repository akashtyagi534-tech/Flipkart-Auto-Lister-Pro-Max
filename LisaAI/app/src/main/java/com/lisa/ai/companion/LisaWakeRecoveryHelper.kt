package com.lisa.ai.companion

import java.io.File

object LisaWakeRecoveryHelper {

    fun cleanStagingAndFallbackText(filesDir: File, rawStatus: String): String {
        val staging = File(filesDir, "vosk_staging")
        if (staging.exists()) {
            staging.deleteRecursively()
        }
        val lower = rawStatus.lowercase()
        return if (lower.contains("zip extract fail") || lower.contains("wake model issue")) {
            "Wake Pad ON — tap mic se baat karo"
        } else {
            rawStatus
        }
    }
}