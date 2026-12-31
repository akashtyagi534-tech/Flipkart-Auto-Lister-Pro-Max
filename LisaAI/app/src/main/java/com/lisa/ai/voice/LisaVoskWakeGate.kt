package com.lisa.ai.voice

import android.content.Context
import java.util.Locale

/**
 * Wake sensitivity presets for the offline Vosk detector.
 *
 * - [LOW]: only a final "hey lisa" phrase triggers (fewest false wakes).
 * - [MEDIUM]: any final transcript containing the word "lisa" triggers.
 * - [HIGH]: partial transcripts are also accepted as soon as "lisa" is recognised.
 */
enum class LisaWakeSensitivity(
    val label: String,
    val minConfidence: Float,
    val allowPartial: Boolean,
    val requireHeyPhrase: Boolean,
) {
    LOW(
        label = "Low",
        minConfidence = 1.0f,
        allowPartial = false,
        requireHeyPhrase = true,
    ),
    MEDIUM(
        label = "Medium",
        minConfidence = 1.0f,
        allowPartial = false,
        requireHeyPhrase = false,
    ),
    HIGH(
        label = "High",
        minConfidence = 0.8f,
        allowPartial = true,
        requireHeyPhrase = false,
    ),
    ;

    companion object {
        fun fromName(raw: String?): LisaWakeSensitivity =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MEDIUM
    }
}

data class LisaWakeSettings(
    val sensitivity: LisaWakeSensitivity = LisaWakeSensitivity.MEDIUM,
    val cooldownEnabled: Boolean = true,
    val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    companion object {
        const val DEFAULT_COOLDOWN_MS = 3500L
    }
}

/** Result of a wake-word evaluation (keyword + confidence for logging/telemetry). */
data class LisaWakeDecision(
    val keyword: String,
    val confidence: Float,
)

/** Pure text matcher for "Hey Lisa" / "Lisa" with word-boundary safety. */
object LisaWakeMatcher {
    private val nonWord = Regex("[^a-z\\s]")
    private val multiSpace = Regex("\\s+")

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(nonWord, " ")
            .replace(multiSpace, " ")
            .trim()

    fun tokens(text: String): List<String> {
        val normalized = normalize(text)
        if (normalized.isBlank()) return emptyList()
        return normalized.split(' ')
    }

    fun hasLisa(text: String): Boolean = tokens(text).any { it == "lisa" }

    fun hasHeyLisa(text: String): Boolean {
        val words = tokens(text)
        for (index in 0 until words.size - 1) {
            if (words[index] == "hey" && words[index + 1] == "lisa") return true
        }
        return false
    }
}

/**
 * Debounce + sensitivity gate shared by the Vosk recognizer loop and JVM unit tests.
 * Thread-safe enough for a single detector worker; timestamps are monotonic milliseconds.
 */
class LisaWakeTriggerGate(
    initialSettings: LisaWakeSettings = LisaWakeSettings(),
) {
    @Volatile
    var settings: LisaWakeSettings = initialSettings

    @Volatile
    private var lastTriggerAtMs: Long = Long.MIN_VALUE

    fun updateSettings(newSettings: LisaWakeSettings) {
        settings = newSettings
    }

    fun reset() {
        lastTriggerAtMs = Long.MIN_VALUE
    }

    /**
     * Returns a [LisaWakeDecision] when the transcript matches the current sensitivity and
     * is outside the wake cooldown window; otherwise null. A successful match starts the
     * cooldown window (when enabled).
     */
    fun evaluate(text: String, isFinal: Boolean, nowMs: Long): LisaWakeDecision? {
        val current = settings
        if (text.isBlank()) return null
        val candidate: LisaWakeDecision = when {
            current.sensitivity.requireHeyPhrase -> {
                if (!LisaWakeMatcher.hasHeyLisa(text)) return null
                LisaWakeDecision(keyword = "Hey Lisa", confidence = if (isFinal) 1.0f else 0.9f)
            }
            else -> {
                if (!LisaWakeMatcher.hasLisa(text)) return null
                if (isFinal) {
                    LisaWakeDecision(
                        keyword = if (LisaWakeMatcher.hasHeyLisa(text)) "Hey Lisa" else "Lisa",
                        confidence = 1.0f,
                    )
                } else {
                    if (!current.sensitivity.allowPartial) return null
                    LisaWakeDecision(
                        keyword = if (LisaWakeMatcher.hasHeyLisa(text)) "Hey Lisa" else "Lisa",
                        confidence = 0.8f,
                    )
                }
            }
        }
        if (candidate.confidence < current.sensitivity.minConfidence) return null

        if (current.cooldownEnabled) {
            val cooldown = current.cooldownMs.coerceAtLeast(0L)
            if (lastTriggerAtMs != Long.MIN_VALUE) {
                val elapsed = nowMs - lastTriggerAtMs
                if (elapsed in 0 until cooldown) return null
            }
        }
        lastTriggerAtMs = nowMs
        return candidate
    }

    fun shouldTrigger(text: String, isFinal: Boolean, nowMs: Long): Boolean =
        evaluate(text, isFinal, nowMs) != null
}

/** SharedPreferences persistence for wake sensitivity and cooldown settings. */
object LisaWakeSettingsStore {
    private const val PREFS_NAME = "lisa_vosk_wake_prefs"
    private const val KEY_SENSITIVITY = "sensitivity"
    private const val KEY_COOLDOWN_ENABLED = "cooldown_enabled"

    fun load(context: Context): LisaWakeSettings = runCatching {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        LisaWakeSettings(
            sensitivity = LisaWakeSensitivity.fromName(prefs.getString(KEY_SENSITIVITY, null)),
            cooldownEnabled = prefs.getBoolean(KEY_COOLDOWN_ENABLED, true),
        )
    }.getOrDefault(LisaWakeSettings())

    fun setSensitivity(context: Context, sensitivity: LisaWakeSensitivity) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SENSITIVITY, sensitivity.name)
                .apply()
        }
    }

    fun setCooldownEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_COOLDOWN_ENABLED, enabled)
                .apply()
        }
    }
}
