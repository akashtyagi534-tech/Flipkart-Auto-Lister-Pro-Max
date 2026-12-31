package com.lisa.ai.skills

data class LisaSkillDefinition(
    val id: String,
    val title: String,
    val promptHint: String = "",
    val isLocalOnly: Boolean = false,
)

object LisaSkillPromptBridge {

    private const val MAX_HINT_CHARS = 600

    fun buildActiveSkillContext(
        activeSkills: List<LisaSkillDefinition>,
        userInput: String,
    ): String {
        val query = userInput.trim().lowercase()
        if (query.isBlank() || activeSkills.isEmpty()) return ""

        val hints = activeSkills
            .filter { !it.isLocalOnly && it.promptHint.isNotBlank() }
            .filter { skill ->
                val tokens = (skill.id.split("-", "_") + skill.title.lowercase().split(" "))
                    .filter { it.length >= 3 }
                tokens.any { query.contains(it) }
            }
            .take(2)
            .map { "- [${it.title}]: ${it.promptHint.trim()}" }

        if (hints.isEmpty()) return ""

        return buildString {
            appendLine("Active LISA skill guidance (follow concisely):")
            hints.forEach { appendLine(it) }
        }.trim().take(MAX_HINT_CHARS)
    }
}
