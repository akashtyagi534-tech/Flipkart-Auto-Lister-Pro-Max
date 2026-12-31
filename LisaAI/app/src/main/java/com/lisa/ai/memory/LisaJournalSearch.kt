package com.lisa.ai.memory

import android.content.Context
import java.io.File

object LisaJournalSearch {

    fun filterEntries(
        entries: List<LisaMemoryEntry>,
        query: String,
    ): List<LisaMemoryEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries
        return entries.filter { entry ->
            entry.text.lowercase().contains(q) ||
                entry.category.lowercase().contains(q)
        }
    }

    fun listBackupFiles(context: Context): List<File> {
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val backupDir = File(baseDir, "backups")
        if (!backupDir.exists()) return emptyList()
        return backupDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
            .sortedByDescending { it.lastModified() }
    }

    fun restoreFromFile(
        store: LisaJournalStore,
        backupFile: File,
    ): Result<Int> = runCatching {
        val json = backupFile.readText(Charsets.UTF_8)
        LisaJournalBackupRunner.restoreFromJson(store, json)
    }
}
