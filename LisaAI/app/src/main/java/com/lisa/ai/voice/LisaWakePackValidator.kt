package com.lisa.ai.voice

import android.content.Context
import java.io.File

data class LisaWakePackReport(
    val ready: Boolean,
    val source: String,
    val detectedFiles: List<String>,
    val missingReason: String? = null,
)

object LisaWakePackValidator {

    private val supportedExtensions = setOf("onnx", "bin", "tflite", "ppn", "json", "tokens")

    fun inspect(
        context: Context,
        config: LisaWakeWordEngine.Config = LisaWakeWordEngine.Config(),
    ): LisaWakePackReport {
        val assetFiles = runCatching {
            context.assets.list(config.modelDirName)
                .orEmpty()
                .filter { name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext in supportedExtensions
                }
        }.getOrDefault(emptyList())

        if (assetFiles.isNotEmpty()) {
            return LisaWakePackReport(
                ready = true,
                source = "assets/${config.modelDirName}",
                detectedFiles = assetFiles.sorted(),
            )
        }

        val localDir = File(context.filesDir, config.modelDirName)
        val localFiles = localDir.listFiles()
            .orEmpty()
            .filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    file.extension.lowercase() in supportedExtensions
            }

        if (localFiles.isNotEmpty()) {
            return LisaWakePackReport(
                ready = true,
                source = "files/${config.modelDirName}",
                detectedFiles = localFiles.map { it.name }.sorted(),
            )
        }

        return LisaWakePackReport(
            ready = false,
            source = config.modelDirName,
            detectedFiles = emptyList(),
            missingReason = "No ONNX/TFLite/PPN wake files found in assets or filesDir.",
        )
    }
}
