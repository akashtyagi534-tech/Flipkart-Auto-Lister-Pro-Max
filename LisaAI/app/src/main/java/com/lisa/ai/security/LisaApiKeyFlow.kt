package com.lisa.ai.security

import android.content.Context

/**
 * Single-block helper for LisaAI API Key flow:
 * - Reads key from LisaSecureStorage (AES-256-GCM)
 * - Migrates legacy SharedPreferences key once and removes plain key
 * - Saves/clears key cleanly for app/device switch flows
 */
object LisaApiKeyFlow {

    // "lisa_ai_settings" is LisaViewModel's historical store; "lisa_ai_prefs" kept for compatibility.
    private val LEGACY_PREFS_NAMES = listOf("lisa_ai_settings", "lisa_ai_prefs")
    private const val LEGACY_KEY_GEMINI = "gemini_api_key"
    private const val SECURE_KEY_GEMINI = "lisa_gemini_api_key_v1"

    fun loadOrMigrateGeminiKey(context: Context): String? {
        val appContext = context.applicationContext
        val secure = LisaSecureStorage(appContext)

        secure.get(SECURE_KEY_GEMINI)?.takeIf { it.isNotBlank() }?.let { return it }

        val legacyKey = LEGACY_PREFS_NAMES.firstNotNullOfOrNull { prefsName ->
            appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getString(LEGACY_KEY_GEMINI, null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } ?: return null

        if (secure.save(SECURE_KEY_GEMINI, legacyKey)) {
            removeLegacyKeys(appContext)
        }
        return legacyKey
    }

    fun saveGeminiKey(context: Context, apiKey: String): Boolean {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return false
        val appContext = context.applicationContext
        val saved = LisaSecureStorage(appContext).save(SECURE_KEY_GEMINI, clean)
        if (saved) {
            removeLegacyKeys(appContext)
        }
        return saved
    }

    fun clearGeminiKey(context: Context) {
        val appContext = context.applicationContext
        LisaSecureStorage(appContext).delete(SECURE_KEY_GEMINI)
        removeLegacyKeys(appContext)
    }

    fun hasGeminiKey(context: Context): Boolean =
        !loadOrMigrateGeminiKey(context).isNullOrBlank()

    private fun removeLegacyKeys(appContext: Context) {
        LEGACY_PREFS_NAMES.forEach { prefsName ->
            appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .remove(LEGACY_KEY_GEMINI)
                .apply()
        }
    }
}
