package com.lisa.ai.companion

import java.util.Locale

/**
 * Parses multi-step social send commands into a bounded [SocialSendPlan].
 *
 * Supported patterns (Hinglish / English):
 *   - "whatsapp open karo aur amit big basket ko hi send karo"
 *   - "insta par rahul ko kal milte hain bhejo"
 *   - "messenger se sara ko hello likh do"
 *   - "telegram par neha ko message bhejo"
 *
 * The channel token is optional — when omitted, WhatsApp is the default and the channel
 * keyword is detected anywhere in the sentence.
 */
data class SocialSendPlan(
    val packageName: String,
    val channelLabel: String,
    val recipient: String,
    val message: String,
)

object LisaSocialCommandParser {

    private val channelPackages = listOf(
        "com.whatsapp" to listOf("whatsapp", "wa"),
        "com.instagram.android" to listOf("instagram", "insta", "ig"),
        "com.facebook.orca" to listOf("messenger", "fb", "facebook"),
        "org.telegram.messenger" to listOf("telegram", "tg"),
    )

    // Matches: <channel?> <recipient> ko/को <message> send/bhej/bhejo/likh/likho/msg/message <karo/kar/do/de?>
    private val sendPattern = Regex(
        """(?i)\s*(?:(whatsapp|wa|instagram|insta|ig|messenger|fb|facebook|telegram|tg)\s+)?""" +
            """(.+?)\s+(?:ko|को)\s+(.+?)\s+(?:send|bhej|bhejo|likh|likho|msg|message)""" +
            """(?:\s+karo|\s+kar|\s+do|\s+de)?\s*$"""
    )

    private val fillerWords = Regex("""(?i)\b(open\s+karo|kholo|aur|fir|phir|please|lisa|babu|se|par|pe)\b""")

    /**
     * Returns a [SocialSendPlan] when the input is a social multi-step send command;
     * null otherwise (so the caller can fall through to the offline router / LLM).
     */
    fun parseSendPlan(rawInput: String): SocialSendPlan? {
        val cleaned = rawInput
            .replace(fillerWords, " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val match = sendPattern.find(cleaned) ?: return null
        val rawChannel = match.groupValues[1]?.orEmpty()?.lowercase(Locale.ROOT) ?: ""
        val recipient = match.groupValues[2]?.trim()?.lowercase(Locale.ROOT) ?: ""
        val message = match.groupValues[3]?.trim()?.lowercase(Locale.ROOT) ?: ""
        if (recipient.isBlank() || message.isBlank()) return null

        val (pkg, label) = resolveChannel(rawChannel, cleaned)
        return SocialSendPlan(
            packageName = pkg,
            channelLabel = label,
            recipient = recipient,
            message = message,
        )
    }

    private fun resolveChannel(rawChannel: String, fullText: String): Pair<String, String> {
        val source = if (rawChannel.isNotBlank()) rawChannel else fullText.lowercase(Locale.ROOT)
        for ((pkg, keys) in channelPackages) {
            if (keys.any { key -> Regex("""(?i)\b${Regex.escape(key)}\b""").containsMatchIn(source) }) {
                val label = when (pkg) {
                    "com.instagram.android" -> "Instagram"
                    "com.facebook.orca" -> "Facebook"
                    "org.telegram.messenger" -> "Telegram"
                    else -> "WhatsApp"
                }
                return pkg to label
            }
        }
        return "com.whatsapp" to "WhatsApp"
    }
}
