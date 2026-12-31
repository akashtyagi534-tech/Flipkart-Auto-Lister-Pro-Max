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
        // 1. Extracted offline Vosk model in internal storage (the primary wake engine).
        val voskReady = runCatching { LisaVoskWakeSetup.isModelReady(context) }
            .getOrDefault(false)
        if (voskReady) {
            val voskDir = runCatching { LisaVoskWakeSetup.resolveModelDir(context) }.getOrNull()
            val keyFiles = voskDir?.let { dir ->
                listOf(
                    "am/final.mdl",
                    "conf/model.conf",
                    "conf/mfcc.conf",
                    "graph/HCLr.fst",
                    "graph/Gr.fst",
                ).filter { relative ->
                    val file = File(dir, relative)
                    file.isFile && file.length() > 0L
                }
            }.orEmpty()
            return LisaWakePackReport(
                ready = true,
                source = "files/${LisaVoskWakeSetup.MODELS_ROOT_NAME}/${LisaVoskWakeSetup.MODEL_FOLDER_NAME}",
                detectedFiles = keyFiles.ifEmpty { listOf(LisaVoskWakeSetup.MODEL_FOLDER_NAME) },
            )
        }

        // 2. Bundled Vosk zip shipped in assets; extracted on first wake-service start.
        val bundledVosk = runCatching {
            context.assets.list(LisaVoskWakeSetup.ASSET_DIR)
                .orEmpty()
                .any { it == LisaVoskWakeSetup.ARCHIVE_NAME }
        }.getOrDefault(false)
        if (bundledVosk) {
            return LisaWakePackReport(
                ready = true,
                source = "assets/${LisaVoskWakeSetup.ASSET_DIR} (first start par extract hota hai)",
                detectedFiles = listOf(LisaVoskWakeSetup.ARCHIVE_NAME),
            )
        }

        // 3. Legacy/custom ONNX / TFLite / PPN wake packs (kept for compatibility).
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
            missingReason = "No Vosk/ONNX/TFLite/PPN wake files found in assets or filesDir.",
        )
    }
}
