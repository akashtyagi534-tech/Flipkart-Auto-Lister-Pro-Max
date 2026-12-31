package com.lisa.ai.voice

import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaAvatarExpression
import java.util.Locale

/**
 * Emotion-aware Hinglish voice profiles.
 *
 * CARING_WARM  -> soft, unhurried, comforting (sad / caring / goodbye arcs)
 * PLAYFUL_BANTER -> elevated, expressive, reactive (jealous / banter / laugh arcs)
 * TUTOR_CLEAR  -> crisp, clear, step-by-step (guide / recipe / explanation arcs)
 */
enum class LisaVoiceStyle(
    val id: String,
    val label: String,
    val basePitch: Float,
    val baseRate: Float,
    val pauseMs: Long,
) {
    CARING_WARM(
        id = "caring_warm",
        label = "Caring Lisa",
        basePitch = 1.04f,
        baseRate = 0.94f,
        pauseMs = 150L,
    ),
    PLAYFUL_BANTER(
        id = "playful_banter",
        label = "Playful Banter",
        basePitch = 1.13f,
        baseRate = 1.04f,
        pauseMs = 110L,
    ),
    TUTOR_CLEAR(
        id = "tutor_clear",
        label = "Guide Clear",
        basePitch = 1.08f,
        baseRate = 1.00f,
        pauseMs = 125L,
    ),
}

/** A complete plan for one spoken reply: style, sentence/clause chunks, tuned pitch/rate and optional lead cue. */
data class LisaUtterancePlan(
    val style: LisaVoiceStyle,
    val chunks: List<String>,
    val pitch: Float,
    val speechRate: Float,
    val leadCue: String?,
)

/** Device-independent voice description so ranking logic can be unit-tested without Android TTS. */
data class LisaVoiceCandidate(
    val name: String,
    val localeTag: String,
    val isNetworkRequired: Boolean,
    val quality: Int,
)

/**
 * Offline Hinglish prosody engine:
 * - normalizes markdown / emojis / acronyms / punctuation pauses for device TTS
 * - selects an emotion-aware voice style
 * - splits long replies into sentence/clause chunks so the first word starts sooner
 * - keeps pitch/rate inside safe, non-robotic limits
 * Pure Kotlin, no Android dependencies.
 */
object LisaProsodyEngine {
    const val MIN_PITCH = 0.82f
    const val MAX_PITCH = 1.32f
    const val MIN_RATE = 0.76f
    const val MAX_RATE = 1.25f
    const val DEFAULT_MAX_CHUNK_CHARS = 175
    const val HIGH_QUALITY_THRESHOLD = 400

    private val emojiOrSymbolRegex = Regex("[\\p{So}\\p{Sk}\\p{Cn}]+")
    private val markdownRegex = Regex("[*_`~#]+")
    private val urlRegex = Regex("https?://\\S+")
    private val multiSpaceRegex = Regex("\\s+")
    private val sentenceSplitRegex = Regex("(?<=[.!?।॥])\\s+")

    private val banterCues = listOf(
        "नाराज", "सॉरी", "jealous", "भैया", "उफ़", "uff", "attitude", "शरारत",
        "naraaz", "naraz", "nakhre", "sharma", "haww", "hmmph", "hmph", "sorry",
    )
    private val caringCues = listOf(
        "उदास मत हो", "उदास मत होना", "udas mat ho", "मैं हूं ना", "main hoon na",
        "तुम्हारे साथ", "tumhare saath", "tumhara saath", "saath hoon", "साथ हूं",
    )
    private val guideCues = listOf(
        "step", "मिनट", "चम्मच", "रेसिपी", "recipe", "चाय", "कॉफ़ी", "coffee", "chai",
        "kaise banaye", "kaise banate", "tarika", "तरीका", "guide",
    )
    private val femaleVoiceCues = listOf(
        "female", "tdf", "hi-in-x-hia", "en-in-x-ene", "swara", "kalpana", "heera", "aditi",
    )

    /**
     * Converts raw assistant markdown into TTS-friendly Hinglish text.
     * Keeps Devanagari and danda intact, removes emojis/markdown, turns dramatic pauses
     * ("...", "—", " - ") into comma breath breaks and expands common English acronyms.
     */
    fun normalizeForHinglishTts(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace(urlRegex, " ")
            .replace(markdownRegex, " ")
            .replace(emojiOrSymbolRegex, " ")
            .replace("\uFE0F", "")
            .replace("\u200D", "")
            .replace(Regex("\\s*\\n+\\s*"), " । ")
            .replace("...", ", ")
            .replace("…", ", ")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace(" - ", ", ")
            .replace(Regex("\\bAI\\b", RegexOption.IGNORE_CASE), "एआई")
            .replace(Regex("\\bTTS\\b", RegexOption.IGNORE_CASE), "वॉइस")
            .replace(Regex("\\bOK\\b", RegexOption.IGNORE_CASE), "ओके")
            .replace(Regex("\\bBTW\\b", RegexOption.IGNORE_CASE), "बाय द वे")
            .replace(Regex("\\s*,\\s*"), ", ")
            .replace(Regex("(,\\s*)+"), ", ")
            .replace(multiSpaceRegex, " ")
            .replace(Regex("^[,\\s।]+"), "")
            .trim()
    }

    fun selectStyle(
        text: String,
        emotion: LisaAvatarEmotionState,
        preferredStyle: LisaVoiceStyle? = null,
    ): LisaVoiceStyle {
        if (preferredStyle != null) return preferredStyle
        val lower = text.lowercase(Locale.ROOT)
        val hasBanterCue = banterCues.any { lower.contains(it) }
        val hasCaringCue = caringCues.any { lower.contains(it) }
        val hasGuideCue = guideCues.any { lower.contains(it) }
        return when {
            hasCaringCue -> LisaVoiceStyle.CARING_WARM
            emotion.expression == LisaAvatarExpression.SAD ||
                emotion.expression == LisaAvatarExpression.GOODBYE -> LisaVoiceStyle.CARING_WARM
            emotion.expression == LisaAvatarExpression.LAUGH ||
                emotion.expression == LisaAvatarExpression.SURPRISED ||
                emotion.expression == LisaAvatarExpression.BANTER ||
                hasBanterCue -> LisaVoiceStyle.PLAYFUL_BANTER
            hasGuideCue || emotion.expression == LisaAvatarExpression.EXPLAINING -> LisaVoiceStyle.TUTOR_CLEAR
            emotion.expression == LisaAvatarExpression.HAPPY ||
                emotion.expression == LisaAvatarExpression.GREETING ||
                emotion.expression == LisaAvatarExpression.MUSIC -> LisaVoiceStyle.PLAYFUL_BANTER
            else -> LisaVoiceStyle.CARING_WARM
        }
    }

    fun buildPlan(
        rawReply: String,
        emotion: LisaAvatarEmotionState,
        preferredStyle: LisaVoiceStyle? = null,
        maxChunkChars: Int = DEFAULT_MAX_CHUNK_CHARS,
    ): LisaUtterancePlan {
        val style = selectStyle(rawReply, emotion, preferredStyle)
        val limit = maxChunkChars.coerceAtLeast(40)
        val normalized = normalizeForHinglishTts(rawReply)
        if (normalized.isBlank()) {
            return LisaUtterancePlan(
                style = style,
                chunks = emptyList(),
                pitch = style.basePitch,
                speechRate = style.baseRate,
                leadCue = null,
            )
        }

        val sentences = normalized
            .split(sentenceSplitRegex)
            .flatMap { splitOversized(it.trim(), limit) }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences) {
            if (current.isEmpty()) {
                current.append(sentence)
            } else if (current.length + 1 + sentence.length <= limit) {
                current.append(' ').append(sentence)
            } else {
                chunks.add(current.toString())
                current.clear()
                current.append(sentence)
            }
        }
        if (current.isNotEmpty()) chunks.add(current.toString())

        val pitchDelta = when (emotion.expression) {
            LisaAvatarExpression.SAD -> -0.06f
            LisaAvatarExpression.LAUGH, LisaAvatarExpression.HAPPY -> 0.05f
            LisaAvatarExpression.SURPRISED -> 0.07f
            LisaAvatarExpression.THINK -> -0.02f
            LisaAvatarExpression.BANTER -> 0.06f
            else -> 0f
        }
        val rateDelta = when (emotion.expression) {
            LisaAvatarExpression.SAD -> -0.07f
            LisaAvatarExpression.EXPLAINING -> -0.03f
            LisaAvatarExpression.LAUGH -> 0.04f
            LisaAvatarExpression.BANTER -> 0.03f
            else -> 0f
        }

        val startsWithCue = normalized.startsWith("हम्म") || normalized.startsWith("अच्छा")
        val leadCue = when {
            startsWithCue -> null
            emotion.expression == LisaAvatarExpression.LAUGH -> "हम्म, "
            style == LisaVoiceStyle.PLAYFUL_BANTER && normalized.length > 40 -> "अच्छा, "
            else -> null
        }

        return LisaUtterancePlan(
            style = style,
            chunks = chunks,
            pitch = (style.basePitch + pitchDelta).coerceIn(MIN_PITCH, MAX_PITCH),
            speechRate = (style.baseRate + rateDelta).coerceIn(MIN_RATE, MAX_RATE),
            leadCue = leadCue,
        )
    }

    /** Combines user preset pitch, prosody plan pitch and caller scale into a safe TTS range. */
    fun mixPitch(presetPitch: Float, planPitch: Float, pitchScale: Float): Float =
        (presetPitch * planPitch * pitchScale.coerceIn(0.8f, 1.25f)).coerceIn(0.6f, 1.6f)

    /** Combines user preset rate, prosody plan rate and caller scale into a safe TTS range. */
    fun mixRate(presetRate: Float, planRate: Float, rateScale: Float): Float =
        (presetRate * planRate * rateScale.coerceIn(0.8f, 1.25f)).coerceIn(0.6f, 1.5f)

    private fun splitOversized(sentence: String, limit: Int): List<String> {
        if (sentence.length <= limit) return listOf(sentence)
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        sentence.split(' ').filter { it.isNotBlank() }.forEach { word ->
            when {
                word.length > limit -> {
                    if (current.isNotEmpty()) {
                        parts.add(current.toString())
                        current.clear()
                    }
                    word.chunked(limit).forEach { parts.add(it) }
                }
                current.isEmpty() -> current.append(word)
                current.length + 1 + word.length <= limit -> current.append(' ').append(word)
                else -> {
                    parts.add(current.toString())
                    current.clear()
                    current.append(word)
                }
            }
        }
        if (current.isNotEmpty()) parts.add(current.toString())
        return parts
    }

    // ------------------------------------------------------------------
    // Device voice ranking (hi-IN / en-IN female voices, offline first)
    // ------------------------------------------------------------------

    fun isIndianVoice(localeTag: String, name: String): Boolean {
        val tag = localeTag.lowercase(Locale.ROOT)
        val lowerName = name.lowercase(Locale.ROOT)
        return tag.startsWith("hi") || tag.endsWith("-in") || lowerName.contains("-in-")
    }

    /** Returns a ranking score for an Indian voice, or null when the voice is not Indian. */
    fun scoreVoice(candidate: LisaVoiceCandidate, preferredLanguage: String = "hi"): Int? {
        val tag = candidate.localeTag.lowercase(Locale.ROOT)
        val name = candidate.name.lowercase(Locale.ROOT)
        if (!isIndianVoice(tag, name)) return null
        val preferred = preferredLanguage.lowercase(Locale.ROOT).take(2)
        var score = 0
        if (tag.startsWith(preferred)) score += 50
        if (tag.startsWith("hi")) score += 15
        if (femaleVoiceCues.any { name.contains(it) }) score += 30
        if (!candidate.isNetworkRequired) score += 10
        if (candidate.quality >= HIGH_QUALITY_THRESHOLD) score += 15
        return score
    }

    /**
     * Picks the best Indian voice for [preferredLanguage] (e.g. "hi" or "en").
     * Offline voices always win over network voices when both are available so
     * replies keep working without internet; returns null when no Indian voice exists.
     */
    fun selectBestVoice(
        candidates: List<LisaVoiceCandidate>,
        preferredLanguage: String = "hi",
    ): LisaVoiceCandidate? {
        val indian = candidates.filter { scoreVoice(it, preferredLanguage) != null }
        if (indian.isEmpty()) return null
        val offline = indian.filter { !it.isNetworkRequired }
        val pool = if (offline.isNotEmpty()) offline else indian
        return pool
            .sortedWith(
                compareByDescending<LisaVoiceCandidate> { scoreVoice(it, preferredLanguage) ?: 0 }
                    .thenBy { it.name },
            )
            .firstOrNull()
    }
}
