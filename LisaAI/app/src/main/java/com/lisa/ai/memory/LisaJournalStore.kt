package com.lisa.ai.memory

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LisaMemoryEntry(
    val id: String,
    val category: String, // "Journal" ya "Yaadein"
    val text: String,
    val createdAtEpochMs: Long,
)

class LisaJournalStore(context: Context) {
    private val file = File(context.filesDir, "lisa_journal_yaadein.json")

    @Synchronized
    fun listEntries(limit: Int = 50): List<LisaMemoryEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        LisaMemoryEntry(
                            id = obj.optString("id"),
                            category = obj.optString("category", "Journal"),
                            text = obj.optString("text"),
                            createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.createdAtEpochMs }.take(limit)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveEntry(category: String, text: String): LisaMemoryEntry? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val entry = LisaMemoryEntry(
            id = "mem_$now",
            category = if (category.equals("Yaadein", ignoreCase = true)) "Yaadein" else "Journal",
            text = clean,
            createdAtEpochMs = now,
        )
        val current = listEntries(limit = 200).toMutableList()
        current.add(0, entry)
        writeEntries(current.take(200))
        return entry
    }

    @Synchronized
    fun deleteEntry(id: String) {
        val filtered = listEntries(limit = 200).filterNot { it.id == id }
        writeEntries(filtered)
    }

    private fun writeEntries(entries: List<LisaMemoryEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("category", e.category)
                    .put("text", e.text)
                    .put("createdAtEpochMs", e.createdAtEpochMs)
            )
        }
        file.parentFile?.mkdirs()
        file.writeText(arr.toString(), Charsets.UTF_8)
    }
}
