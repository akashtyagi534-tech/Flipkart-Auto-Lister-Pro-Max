package com.lisa.ai.voice

import android.content.Context
import java.io.File

data class LisaWakeModelStatus(
    val ready: Boolean,
    val sourceLabel: String,
    val fileCount: Int,
)

object LisaWakeModelLoader {

    fun inspect(
        context: Context,
        config: LisaWakeWordEngine.Config = LisaWakeWordEngine.Config(),
    ): LisaWakeModelStatus {
        val assetFiles = runCatching {
            context.assets.list(config.modelDirName)?.filter { it.isNotBlank() }.orEmpty()
        }.getOrDefault(emptyList())
        if (assetFiles.isNotEmpty()) {
            return LisaWakeModelStatus(
                ready = true,
                sourceLabel = "assets/${config.modelDirName}",
                fileCount = assetFiles.size,
            )
        }

        val dir = File(context.filesDir, config.modelDirName)
        val localFiles = dir.listFiles()?.filter { it.isFile }.orEmpty()
        if (localFiles.isNotEmpty()) {
            return LisaWakeModelStatus(
                ready = true,
                sourceLabel = "files/${config.modelDirName}",
                fileCount = localFiles.size,
            )
        }

        return LisaWakeModelStatus(
            ready = false,
            sourceLabel = "missing (${config.modelDirName})",
            fileCount = 0,
        )
    }
}
