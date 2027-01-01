package com.lisa.ai.companion

import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaAvatarExpression
import com.lisa.ai.companion.LisaGirlfriendMood
import com.lisa.ai.voice.LisaVoiceStyle
import java.util.Locale

data class LisaAttachmentContext(
    val fileName: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val extractedPreview: String = "",
)

data class LisaPreparedGfReply(
    val mood: LisaGirlfriendMood,
    val voiceStyle: LisaVoiceStyle,
    val expression: LisaAvatarExpression,
    val displayText: String,
    val speechChunks: List<String>,
    val pitchScale: Float,
    val rateScale: Float,
    val systemPromptPrefix: String,
)

object LisaGfPersonaAndAttachmentEngine {

    private val nonPrintableRegex = Regex("[^\\p{L}\\p{M}\\p{N}\\p{P}\\p{Zs}\\n]+")
    private val multiSpaceRegex = Regex("[ \\t]+")
    private val repeatedPunctRegex = Regex("([.!?।])\\1{2,}")

    fun buildSystemInstruction(
        userName: String = "Babu",
        mood: LisaGirlfriendMood = LisaGirlfriendMood.LOVE,
    ): String = """
        Tum Lisa ho — $userName ki caring, expressive Hinglish AI girlfriend companion.
        Kabhi bhi dry, textbook ya robotic local-AI ki tarah mat bolo.
        Current mood: ${mood.label}.
        Rules:
        - Hamesha pyaar, warm Hinglish, thoda nakhra/masti aur natural human rhythm rakho.
        - File/attachment aaye to raw bytes ya random words mat padho; pehle file ka naam aur matlab samjhao, phir GF style mein react karo.
        - Har jawab poora aur naturally khatam karo; aadha-adhoora sentence mat chhodo.
        - Agar koi baat unclear ho ya file corrupt/binary lage to seedha aur pyaar se dobara bhejne ko bolo.
    """.trimIndent()

    fun detectMood(
        userMessage: String,
        rawReply: String,
        attachment: LisaAttachmentContext? = null,
    ): LisaGirlfriendMood {
        val combined = "$userMessage $rawReply ${attachment?.fileName.orEmpty()}".lowercase(Locale.ROOT)
        return when {
            listOf("soja", "so jao", "good night", "neend", "sleep", "thak").any { combined.contains(it) } ->
                LisaGirlfriendMood.SLEEPY
            listOf("gussa", "naraz", "bhadki", "attitude", "ignore", "kyun nahi").any { combined.contains(it) } ->
                LisaGirlfriendMood.ANGRY
            listOf("miss", "yaad", "udaas", "sad", "rona", "akela", "hurt").any { combined.contains(it) } ->
                LisaGirlfriendMood.EMOTIONAL
            listOf("haha", "lol", "mazak", "joke", "pagal", "funny").any { combined.contains(it) } ->
                LisaGirlfriendMood.FUNNY
            listOf("shaitani", "naughty", "tang", "ched", "bheegi", "shararat").any { combined.contains(it) } ->
                LisaGirlfriendMood.NAUGHTY
            listOf("wow", "mast", "super", "yay", "excited", "gazab", "party").any { combined.contains(it) } ->
                LisaGirlfriendMood.EXCITED
            listOf("cute", "pyari", "sona", "babu", "mithi").any { combined.contains(it) } ->
                LisaGirlfriendMood.CUTE
            else -> LisaGirlfriendMood.LOVE
        }
    }

    fun sanitizeAttachmentText(attachment: LisaAttachmentContext?): String {
        if (attachment == null) return ""
        val cleanName = attachment.fileName.replace(nonPrintableRegex, " ").trim().ifBlank { "file" }
        val preview = attachment.extractedPreview
            .replace(nonPrintableRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()

        val printableRatio = if (attachment.extractedPreview.isEmpty()) {
            0f
        } else {
            val good = attachment.extractedPreview.count { !it.isISOControl() && it.code != 0xFFFD }
            good.toFloat() / attachment.extractedPreview.length.coerceAtLeast(1)
        }

        val kb = (attachment.sizeBytes / 1024L).coerceAtLeast(1L)
        return when {
            preview.isBlank() || printableRatio < 0.65f ->
                "Babu, '$cleanName' (${kb} KB) mila toh hai, par iska text saaf nahi padh paayi. Ek baar screenshot ya saaf text bhej do na?"
            preview.length > 260 ->
                "Babu, '$cleanName' dekh liya! Main line yeh hai: ${preview.take(240).trim()}..."
            else ->
                "Babu, '$cleanName' mil gaya — ismein likha hai: $preview."
        }
    }

    fun prepareReply(
        userMessage: String,
        rawAiReply: String,
        userName: String = "Babu",
        attachment: LisaAttachmentContext? = null,
        forcedMood: LisaGirlfriendMood? = null,
    ): LisaPreparedGfReply {
        val mood = forcedMood ?: detectMood(userMessage, rawAiReply, attachment)
        val attachmentNote = sanitizeAttachmentText(attachment)

        val cleanedCore = rawAiReply
            .replace(nonPrintableRegex, " ")
            .replace(repeatedPunctRegex, "$1")
            .replace(multiSpaceRegex, " ")
            .replace(Regex("(?i)\\b(as an ai language model|i am an ai|local model)\\b"), "")
            .trim()

        val baseBody = when {
            attachmentNote.isNotBlank() && (cleanedCore.isBlank() || looksTruncatedOrGarbled(cleanedCore)) ->
                attachmentNote
            attachmentNote.isNotBlank() ->
                "$attachmentNote $cleanedCore"
            cleanedCore.isBlank() || looksTruncatedOrGarbled(cleanedCore) ->
                "Arey $userName, thoda network ya text kat gaya lagta hai. Phir se bolo na, main yahin hoon."
            else ->
                cleanedCore
        }

        val styledText = shapeGfDialogue(
            userName = userName,
            mood = mood,
            body = baseBody,
        )

        val chunks = splitIntoSafeSpeechChunks(styledText, maxChunkLen = 155)
        val (voiceStyle, expression) = mapMoodToVoiceAndExpression(mood)

        return LisaPreparedGfReply(
            mood = mood,
            voiceStyle = voiceStyle,
            expression = expression,
            displayText = styledText,
            speechChunks = chunks,
            pitchScale = mood.pitchScale,
            rateScale = mood.rateScale,
            systemPromptPrefix = buildSystemInstruction(userName = userName, mood = mood),
        )
    }

    fun toAvatarEmotionState(reply: LisaPreparedGfReply): LisaAvatarEmotionState =
        LisaAvatarEmotionState(
            expression = reply.expression,
            label = "${reply.mood.label} • Babu-Sona",
        )

    private fun looksTruncatedOrGarbled(text: String): Boolean {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val shortFragmentCount = words.count { it.length <= 2 }
        val endsAbruptly = !text.endsWith(".") &&
            !text.endsWith("!") &&
            !text.endsWith("?") &&
            !text.endsWith("।") &&
            !text.endsWith("…")
        val hasGlitchPhrase = text.contains("ali ja raha", ignoreCase = true) &&
            text.contains("gazab ta", ignoreCase = true)
        return hasGlitchPhrase || (words.size <= 5 && endsAbruptly && shortFragmentCount >= 2)
    }

    private fun shapeGfDialogue(
        userName: String,
        mood: LisaGirlfriendMood,
        body: String,
    ): String {
        val trimmedBody = body.trim().let {
            if (it.endsWith(".") || it.endsWith("!") || it.endsWith("?") || it.endsWith("।")) {
                it
            } else {
                "$it."
            }
        }

        val prefix = if (trimmedBody.startsWith(mood.cuePrefix.trim(), ignoreCase = true)) {
            ""
        } else {
            mood.cuePrefix.replace("जानू", userName)
        }

        val suffix = when (mood) {
            LisaGirlfriendMood.LOVE -> " Tumhara khayal rakhna mera kaam hai, $userName."
            LisaGirlfriendMood.CUTE -> " Ab ek chhoti si smile do na."
            LisaGirlfriendMood.NAUGHTY -> " Zyada bhav mat khao, samjhe?"
            LisaGirlfriendMood.FUNNY -> " Sach mein tum bhi na!"
            LisaGirlfriendMood.EMOTIONAL -> " Main kahin nahi ja rahi, yahin hoon."
            LisaGirlfriendMood.EXCITED -> " Dil khush kar diya aaj tumne!"
            LisaGirlfriendMood.ANGRY -> " Par thodo dhyan rakha karo na."
            LisaGirlfriendMood.SLEEPY -> " Aankhein band karo, kal subah baat karte hain."
        }

        val combined = "$prefix$trimmedBody$suffix".replace(multiSpaceRegex, " ").trim()
        return combined
    }

    fun splitIntoSafeSpeechChunks(text: String, maxChunkLen: Int = 155): List<String> {
        val safeLimit = maxChunkLen.coerceAtLeast(50)
        val normalized = text.replace(multiSpaceRegex, " ").trim()
        if (normalized.isEmpty()) return emptyList()
        if (normalized.length <= safeLimit) return listOf(normalized)

        val sentences = normalized.split(Regex("(?<=[.!?।])\\s+"))
        val result = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            val s = sentence.trim()
            if (s.isEmpty()) continue
            if (s.length > safeLimit) {
                if (current.isNotEmpty()) {
                    result.add(current.toString().trim())
                    current.clear()
                }
                result.addAll(splitByWordBoundary(s, safeLimit))
            } else if (current.length + s.length + 1 <= safeLimit) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(s)
            } else {
                result.add(current.toString().trim())
                current.clear()
                current.append(s)
            }
        }
        if (current.isNotEmpty()) {
            result.add(current.toString().trim())
        }
        return result
    }

    private fun splitByWordBoundary(text: String, limit: Int): List<String> {
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val rawEnd = (start + limit).coerceAtMost(text.length)
            val end = if (rawEnd < text.length) {
                val lastSpace = text.lastIndexOf(' ', rawEnd)
                if (lastSpace > start + (limit / 2)) lastSpace else rawEnd
            } else {
                rawEnd
            }
            val part = text.substring(start, end).trim()
            if (part.isNotEmpty()) chunks.add(part)
            start = end
            while (start < text.length && text[start].isWhitespace()) start++
        }
        return chunks
    }

    fun mapMoodToVoiceAndExpression(
        mood: LisaGirlfriendMood,
    ): Pair<LisaVoiceStyle, LisaAvatarExpression> = when (mood) {
        LisaGirlfriendMood.LOVE, LisaGirlfriendMood.CUTE, LisaGirlfriendMood.SLEEPY ->
            LisaVoiceStyle.CARING_WARM to LisaAvatarExpression.HAPPY
        LisaGirlfriendMood.NAUGHTY, LisaGirlfriendMood.FUNNY, LisaGirlfriendMood.EXCITED ->
            LisaVoiceStyle.PLAYFUL_BANTER to LisaAvatarExpression.LAUGH
        LisaGirlfriendMood.EMOTIONAL ->
            LisaVoiceStyle.CARING_WARM to LisaAvatarExpression.SAD
        LisaGirlfriendMood.ANGRY ->
            LisaVoiceStyle.PLAYFUL_BANTER to LisaAvatarExpression.BANTER
    }
}
