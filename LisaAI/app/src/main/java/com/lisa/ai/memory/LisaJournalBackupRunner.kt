package com.lisa.ai.memory

import android.content.Context
import java.io.File

object LisaJournalBackupRunner {

    fun exportToDownloadsOrFiles(
        context: Context,
        store: LisaJournalStore,
        entries: List<LisaMemoryEntry>,
    ): Result<File> = runCatching {
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val targetDir = File(baseDir, "backups")
        LisaJournalBackup.writeBackupFile(
            targetDir = targetDir,
            entries = entries,
            fileName = "lisa_journal_backup.json",
        ).also {
            // Keep store reference explicit for callers checking active store lifecycle
            store.listEntries(limit = 1)
        }
    }

    fun restoreFromJson(
        store: LisaJournalStore,
        jsonText: String,
    ): Int {
        val parsed = LisaJournalBackup.parseEntries(jsonText)
        var imported = 0
        parsed.forEach { item ->
            if (item.text.isNotBlank()) {
                store.saveEntry(category = item.category, text = item.text)
                imported++
            }
        }
        return imported
    }
}
