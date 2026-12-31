package com.lisa.ai.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Viseme shapes used by the 2.5D avatar mouth rig (English + Hindi Devanagari). */
enum class LisaViseme {
    REST,
    AA,
    EE,
    OO,
    MM,
    FV,
    TH,
    LL,
    SS,
    CH,
    RR,
    KK,
    NEUTRAL,
}

/**
 * Snapshot of the TTS engine progress. Filled by LisaVoiceController from
 * UtteranceProgressListener.onStart/onRangeStart/onDone. When [isSpeaking] is false
 * the mouth is forced closed by [LisaLipSyncEngine.frameAt].
 */
data class LisaLipSyncSource(
    val text: String = "",
    val rangeStart: Int = 0,
    val rangeEnd: Int = 0,
    val hasRange: Boolean = false,
    val isSpeaking: Boolean = false,
    val startedAtNanos: Long = 0L,
    val rangeAtMs: Long = 0L,
    val speechRate: Float = 1f,
)

data class LisaLipSyncFrame(
    val mouthOpen: Float = 0f,
    val mouthWide: Float = 0f,
    val mouthRound: Float = 0f,
    val upperLipRaise: Float = 0f,
    val jawDrop: Float = 0f,
    val viseme: LisaViseme = LisaViseme.REST,
    val progress: Float = 0f,
) {
    companion object {
        val Closed = LisaLipSyncFrame()
    }
}

object LisaLipSyncEngine {

    fun visemeForChar(ch: Char): LisaViseme = when (ch) {
        'अ', 'आ', 'ा', 'ऐ', 'ै', 'a', 'A' -> LisaViseme.AA
        'इ', 'ई', 'ि', 'ी', 'ए', 'े', 'e', 'E', 'i', 'I', 'y', 'Y' -> LisaViseme.EE
        'उ', 'ऊ', 'ु', 'ू', 'ओ', 'ो', 'औ', 'ौ', 'o', 'O', 'u', 'U', 'w', 'W' -> LisaViseme.OO
        'म', 'ब', 'प', 'भ', 'm', 'M', 'b', 'B', 'p', 'P' -> LisaViseme.MM
        'व', 'फ', 'f', 'F', 'v', 'V' -> LisaViseme.FV
        'च', 'छ', 'ज', 'झ', 'c', 'C', 'j', 'J' -> LisaViseme.CH
        'स', 'श', 'ष', 's', 'S', 'z', 'Z' -> LisaViseme.SS
        'त', 'थ', 'द', 'ध', 'न', 'ट', 'ठ', 'ड', 'ढ', 'ण', 't', 'T', 'd', 'D', 'n', 'N' -> LisaViseme.TH
        'ल', 'l', 'L' -> LisaViseme.LL
        'र', 'r', 'R' -> LisaViseme.RR
        'क', 'ख', 'ग', 'घ', 'q', 'Q', 'k', 'K', 'g', 'G', 'x' -> LisaViseme.KK
        'ह', 'h', 'H' -> LisaViseme.AA
        ' ', '\n', '\t', '.', ',', '!', '?', '-', '।', ';', ':', '\'', '"', '—' -> LisaViseme.REST
        else -> LisaViseme.NEUTRAL
    }

    fun frameAt(source: LisaLipSyncSource, elapsedMs: Long): LisaLipSyncFrame {
        if (!source.isSpeaking || source.text.isBlank()) return LisaLipSyncFrame.Closed
        val text = source.text
        val safeElapsed = elapsedMs.coerceAtLeast(0L)
        val rate = source.speechRate.coerceIn(0.6f, 1.5f)
        val msPerChar = (86f / rate).toLong().coerceAtLeast(45L)
        val index = resolveIndex(source, safeElapsed, rate, msPerChar)
        val current = visemeForChar(text[index])
        val previous = if (index > 0) visemeForChar(text[index - 1]) else current
        val localPhase = ((safeElapsed % msPerChar).toFloat() / msPerChar.toFloat()).coerceIn(0f, 1f)
        val blend = (1f - localPhase) * 0.30f
        val envelope = 0.62f + 0.38f * abs(sin(localPhase * PI.toFloat()))
        val open = (openFor(current) * (1f - blend) + openFor(previous) * blend) * envelope
        val wide = wideFor(current) * (1f - blend) + wideFor(previous) * blend
        val round = roundFor(current) * (1f - blend) + roundFor(previous) * blend
        return LisaLipSyncFrame(
            mouthOpen = open.coerceIn(0f, 1f),
            mouthWide = wide.coerceIn(0f, 1f),
            mouthRound = round.coerceIn(0f, 1f),
            upperLipRaise = (open * 0.55f).coerceIn(0f, 1f),
            jawDrop = (open * (0.75f + 0.25f * open)).coerceIn(0f, 1f),
            viseme = current,
            progress = ((index + 1).toFloat() / text.length.toFloat()).coerceIn(0f, 1f),
        )
    }

    private fun resolveIndex(
        source: LisaLipSyncSource,
        elapsedMs: Long,
        rate: Float,
        msPerChar: Long,
    ): Int {
        val lastIndex = source.text.lastIndex
        if (source.hasRange && source.rangeStart in 0..lastIndex) {
            val start = source.rangeStart.coerceIn(0, lastIndex)
            val endInclusive = (source.rangeEnd - 1).coerceIn(start, lastIndex)
            val sinceRange = (elapsedMs - source.rangeAtMs).coerceAtLeast(0L)
            val length = (endInclusive - start + 1).coerceAtLeast(1)
            val offset = ((sinceRange / msPerChar).toInt()) % length
            return (start + offset).coerceIn(start, endInclusive)
        }
        val estimated = (elapsedMs / msPerChar).toInt()
        // TTS range callbacks are optional on some engines; keep a steady syllable fallback,
        // still strictly gated by the engine's real speaking start/done state.
        return estimated.coerceIn(0, lastIndex)
    }

    private fun openFor(viseme: LisaViseme): Float = when (viseme) {
        LisaViseme.REST -> 0f
        LisaViseme.AA -> 0.95f
        LisaViseme.EE -> 0.42f
        LisaViseme.OO -> 0.66f
        LisaViseme.MM -> 0.02f
        LisaViseme.FV -> 0.14f
        LisaViseme.TH -> 0.36f
        LisaViseme.LL -> 0.42f
        LisaViseme.SS -> 0.20f
        LisaViseme.CH -> 0.34f
        LisaViseme.RR -> 0.38f
        LisaViseme.KK -> 0.42f
        LisaViseme.NEUTRAL -> 0.25f
    }

    private fun wideFor(viseme: LisaViseme): Float = when (viseme) {
        LisaViseme.REST -> 0f
        LisaViseme.AA -> 0.55f
        LisaViseme.EE -> 1f
        LisaViseme.OO -> 0.08f
        LisaViseme.MM -> 0.18f
        LisaViseme.FV -> 0.35f
        LisaViseme.TH -> 0.45f
        LisaViseme.LL -> 0.42f
        LisaViseme.SS -> 0.75f
        LisaViseme.CH -> 0.50f
        LisaViseme.RR -> 0.40f
        LisaViseme.KK -> 0.45f
        LisaViseme.NEUTRAL -> 0.40f
    }

    private fun roundFor(viseme: LisaViseme): Float = when (viseme) {
        LisaViseme.OO -> 1f
        LisaViseme.AA -> 0.18f
        LisaViseme.FV, LisaViseme.RR -> 0.35f
        LisaViseme.MM -> 0.15f
        else -> 0f
    }
}
