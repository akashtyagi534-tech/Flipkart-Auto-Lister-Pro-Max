package com.lisa.ai.skills

data class LisaHubCatalogEntry(
    val id: String,
    val name: String,
)

/**
 * Builds a compact prompt block containing the full verified Skills Hub manifest
 * and Plugin Market catalog when the user asks what Lisa can do / which skills exist.
 */
object LisaHubCatalogPrompt {

    private const val MAX_CONTEXT_CHARS = 1000

    private val CATALOG_QUERY_HINTS = listOf(
        "skill",
        "skills",
        "स्किल",
        "स्कील",
        "plugin",
        "plugins",
        "प्लगइन",
        "marketplace",
        "market",
        "kitni",
        "kitne",
        "list",
        "capabilit",
        "kya kya",
        "क्या क्या",
        "कौन-कौन",
        "कौन कौन",
        "features",
        "tools",
    )

    fun isCatalogQuery(userInput: String): Boolean {
        val query = userInput.trim().lowercase()
        if (query.isBlank()) return false
        return CATALOG_QUERY_HINTS.any { hint -> query.contains(hint) }
    }

    fun buildContext(
        skills: List<LisaHubCatalogEntry>,
        plugins: List<LisaHubCatalogEntry>,
        userInput: String,
        maxChars: Int = MAX_CONTEXT_CHARS,
    ): String {
        if (skills.isEmpty() && plugins.isEmpty()) return ""
        if (!isCatalogQuery(userInput)) return ""

        val fullText = buildString {
            appendLine(
                "Lisa Hub verified catalog (use this exact full list when user asks about skills/plugins; do not give only a short generic list):",
            )
            if (skills.isNotEmpty()) {
                appendLine(
                    "Skills Hub (${skills.size}): " +
                        skills.joinToString(", ") { it.id },
                )
            }
            if (plugins.isNotEmpty()) {
                appendLine(
                    "Plugin Market (${plugins.size}): " +
                        plugins.joinToString(", ") { "${it.id} (${it.name})" },
                )
            }
        }.trim()

        if (maxChars <= 0) return ""
        if (fullText.length <= maxChars) return fullText
        return fullText.take(maxChars - 1).trimEnd() + "…"
    }
}
