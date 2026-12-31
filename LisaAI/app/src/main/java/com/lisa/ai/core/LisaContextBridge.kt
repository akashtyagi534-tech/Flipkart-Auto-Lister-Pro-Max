package com.lisa.ai.core

import com.lisa.ai.memory.LisaJournalStore

data class LisaTurnSnapshot(
    val isUser: Boolean,
    val text: String,
)

object LisaContextBridge {

    private const val MAX_TURNS = 6
    private const val MAX_JOURNAL_ITEMS = 3
    private const val MAX_TOTAL_CHARS = 1400

    /**
     * Builds a compact, bounded conversation + journal context block
     * without mutating core engines or injecting local-only commands.
     */
    fun buildContextBlock(
        recentTurns: List<LisaTurnSnapshot>,
        journalStore: LisaJournalStore?,
        skillGuidance: String = "",
    ): String {
        val parts = mutableListOf<String>()

        if (skillGuidance.isNotBlank()) {
            parts += skillGuidance.trim()
        }

        val trimmedTurns = recentTurns
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_TURNS)
        if (trimmedTurns.isNotEmpty()) {
            val historyLines = trimmedTurns.joinToString("\n") { turn ->
                val speaker = if (turn.isUser) "User" else "Lisa"
                "$speaker: ${turn.text.trim().take(220)}"
            }
            parts += "Recent chat:\n$historyLines"
        }

        val journalLines = journalStore
            ?.listEntries(limit = MAX_JOURNAL_ITEMS)
            .orEmpty()
            .filter { it.text.isNotBlank() }
            .joinToString("\n") { entry ->
                "- [${entry.category}] ${entry.text.trim().take(140)}"
            }
        if (journalLines.isNotBlank()) {
            parts += "Saved notes:\n$journalLines"
        }

        if (parts.isEmpty()) return ""
        return parts.joinToString("\n\n").take(MAX_TOTAL_CHARS)
    }
}
