package com.lisa.ai.companion

import com.lisa.ai.voice.LisaGirlfriendMood
import java.util.Locale

data class LisaAttachmentContext(
    val fileName: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val extractedPreview: String = "",
)

data class LisaPreparedReply(
    val mood: LisaGirlfriendMood,
    val displayText: String,
    val speechChunks: List<String>,
    val pitchScale: Float,
    val rateScale: Float,
    val hidePaywallBanner: Boolean = true,
)

object LisaGfPersonaAndAttachmentEngine {

    private val nonPrintableRegex = Regex("[^\\p{L}\\p{M}\\p{N}\\p{P}\\p{Zs}\\n]+")
    private val multiSpaceRegex = Regex("[ \\t]+")
    private val roboticPhrases = listOf(
        Regex("(?i)aaj main aapke liye kya help kar sakti hoon\\??"),
        Regex("(?i)kya baat karni hai ya kya help chahiye\\??"),
        Regex("(?i)as an ai language model"),
    )

    fun sanitizeAttachment(attachment: LisaAttachmentContext?): String {
        if (attachment == null) return ""
        val cleanName = attachment.fileName.replace(nonPrintableRegex, " ").trim().ifBlank { "file" }
        val preview = attachment.extractedPreview
            .replace(nonPrintableRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
        val printableRatio = if (preview.isEmpty()) 0f else {
            val ok = preview.count { !it.isISOControl() && it.code != 0xFFFD }
            ok.toFloat() / preview.length.coerceAtLeast(1)
        }
        val kb = (attachment.sizeBytes / 1024L).coerceAtLeast(1L)
        return when {
            preview.isBlank() || printableRatio < 0.65f ->
                "'$cleanName' ($kb KB) mila hai, par text saaf nahi hai — screenshot ya saaf line bhej do na."
            preview.length > 240 ->
                "'$cleanName' mil gaya: ${preview.take(220).trim()}..."
            else ->
                "'$cleanName' mil gaya: $preview"
        }
    }

    fun prepareReply(
        userMessage: String,
        rawReply: String,
        userName: String = "Babu",
        attachment: LisaAttachmentContext? = null,
        forcedMood: LisaGirlfriendMood? = null,
    ): LisaPreparedReply {
        val mood = forcedMood ?: detectMood("$userMessage $rawReply")
        val note = sanitizeAttachment(attachment)

        var cleaned = rawReply
            .replace(nonPrintableRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()

        roboticPhrases.forEach { cleaned = cleaned.replace(it, "").trim() }

        val core = when {
            note.isNotBlank() && (cleaned.isBlank() || cleaned.length < 6) -> note
            note.isNotBlank() -> "$note — $cleaned"
            cleaned.isBlank() || cleaned.contains("gazab ta", ignoreCase = true) ->
                "Arey $userName, line kat gayi thi; dobara bolo na."
            else -> cleaned
        }

        val prefix = if (core.startsWith(mood.cuePrefix.trim(), true)) "" else mood.cuePrefix
        val shaped = "$prefix$core".replace(multiSpaceRegex, " ").trim()
        val chunks = chunkSpeech(shaped, maxLen = 150)

        return LisaPreparedReply(
            mood = mood,
            displayText = shaped,
            speechChunks = chunks,
            pitchScale = mood.pitchScale,
            rateScale = mood.rateScale,
            hidePaywallBanner = true,
        )
    }

    private fun detectMood(text: String): LisaGirlfriendMood {
        val t = text.lowercase(Locale.ROOT)
        return when {
            listOf("good night", "soja", "neend", "sleep").any { t.contains(it) } -> LisaGirlfriendMood.SLEEPY
            listOf("gussa", "naraz", "ignore", "kyun").any { t.contains(it) } -> LisaGirlfriendMood.ANGRY
            listOf("miss", "yaad", "sad", "rona").any { t.contains(it) } -> LisaGirlfriendMood.EMOTIONAL
            listOf("haha", "lol", "joke", "mazak").any { t.contains(it) } -> LisaGirlfriendMood.FUNNY
            listOf("naughty", "shararat", "tang").any { t.contains(it) } -> LisaGirlfriendMood.NAUGHTY
            listOf("wow", "mast", "gazab", "party").any { t.contains(it) } -> LisaGirlfriendMood.EXCITED
            listOf("cute", "pyari", "sona").any { t.contains(it) } -> LisaGirlfriendMood.CUTE
            else -> LisaGirlfriendMood.LOVE
        }
    }

    private fun chunkSpeech(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val end = (i + maxLen).coerceAtMost(text.length)
            val cut = if (end < text.length) text.lastIndexOf(' ', end).takeIf { it > i + 40 } ?: end else end
            out += text.substring(i, cut).trim()
            i = cut
            while (i < text.length && text[i].isWhitespace()) i++
        }
        return out
    }
}