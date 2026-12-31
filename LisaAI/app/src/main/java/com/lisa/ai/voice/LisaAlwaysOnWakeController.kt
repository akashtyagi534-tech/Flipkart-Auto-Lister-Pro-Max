package com.lisa.ai.voice

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Persistent Always-On wake state.
 *
 * Keeps the user's Wake Pad preference in SharedPreferences and starts/stops the
 * foreground wake service with explicit actions so the service never has to guess
 * whether the user wants Always-On or only a temporary Wake Guard session.
 */
object LisaAlwaysOnWakeController {

    const val ACTION_START_ALWAYS_ON = "com.lisa.ai.action.START_ALWAYS_ON"
    const val ACTION_STOP_ALWAYS_ON = "com.lisa.ai.action.STOP_ALWAYS_ON"

    private const val PREFS_NAME = "lisa_always_on_prefs"
    private const val KEY_ENABLED = "always_on_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()

        val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
            action = if (enabled) ACTION_START_ALWAYS_ON else ACTION_STOP_ALWAYS_ON
        }

        runCatching {
            if (enabled) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            if (!enabled) {
                runCatching { context.stopService(intent) }
            }
        }
    }

    fun syncOnResume(context: Context) {
        if (!isEnabled(context)) return
        val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
            action = ACTION_START_ALWAYS_ON
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
