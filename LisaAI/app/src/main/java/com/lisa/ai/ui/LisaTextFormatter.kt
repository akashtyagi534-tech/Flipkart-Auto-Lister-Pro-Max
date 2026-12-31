package com.lisa.ai.ui

object LisaTextFormatter {

    fun cleanBubbleText(raw: String): String = raw
        .replace(Regex("""\*\*(.*?)\*\*"""), "$1")
        .replace(Regex("""__(.*?)__"""), "$1")
        .replace("`", "")
        .replace("Gemiri", "Gemini", ignoreCase = true)
        .trim()
}
