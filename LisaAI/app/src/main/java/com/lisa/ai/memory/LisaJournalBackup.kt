package com.lisa.ai.memory

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object LisaJournalBackup {

    fun exportJson(entries: List<LisaMemoryEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("category", entry.category)
                    .put("text", entry.text)
                    .put("createdAtEpochMs", entry.createdAtEpochMs),
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("count", entries.size)
            .put("entries", array)
            .toString(2)
    }

    fun writeBackupFile(
        targetDir: File,
        entries: List<LisaMemoryEntry>,
        fileName: String = "lisa_journal_backup.json",
    ): File {
        if (!targetDir.exists()) targetDir.mkdirs()
        val file = File(targetDir, fileName)
        file.writeText(exportJson(entries), Charsets.UTF_8)
        return file
    }

    fun parseEntries(jsonText: String): List<LisaMemoryEntry> {
        val root = JSONObject(jsonText)
        val array = root.optJSONArray("entries") ?: return emptyList()
        val out = ArrayList<LisaMemoryEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val text = obj.optString("text", "").trim()
            if (text.isEmpty()) continue
            val timestampMs = if (obj.has("createdAtEpochMs")) {
                obj.optLong("createdAtEpochMs", 0L)
            } else {
                obj.optLong("timestampMs", 0L)
            }
            out += LisaMemoryEntry(
                id = obj.optString("id", "restored_$i"),
                category = obj.optString("category", "Journal"),
                text = text,
                createdAtEpochMs = timestampMs,
            )
        }
        return out
    }
}
