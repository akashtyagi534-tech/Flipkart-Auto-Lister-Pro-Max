package com.lisa.ai.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Result of installing/validating the offline Vosk wake-word model.
 * Never throws to callers: missing or corrupt archives come back as [ok] = false with a
 * human-readable Hinglish [status].
 */
data class VoskSetupResult(
    val ok: Boolean,
    val modelDir: File?,
    val status: String,
)

/**
 * Installs and validates the bundled offline Vosk English small model.
 *
 * The zip is shipped once in `assets/models/vosk-en-us/` and extracted into internal
 * storage (`filesDir/vosk_models/vosk-model-small-en-us-0.15`) so Vosk's native
 * `Model(path)` can load it. Extraction is zip-slip safe, size capped and staged so a
 * failed/corrupt archive never leaves a half-written model behind.
 */
object LisaVoskWakeSetup {
    const val ARCHIVE_NAME = "vosk-model-small-en-us-0.15.zip"
    const val MODEL_FOLDER_NAME = "vosk-model-small-en-us-0.15"
    const val MODELS_ROOT_NAME = "vosk_models"
    const val ASSET_DIR = "models/vosk-en-us"
    const val ASSET_ZIP_PATH = "$ASSET_DIR/$ARCHIVE_NAME"

    /** Smallest archive we treat as a plausible model zip (corrupt/empty files are smaller). */
    const val MIN_ARCHIVE_BYTES = 1024L

    /** Hard cap for extracted model data to guard against zip bombs. */
    const val MAX_EXTRACTED_BYTES = 256L * 1024L * 1024L

    private val REQUIRED_MODEL_FILES = listOf(
        "am/final.mdl",
        "conf/model.conf",
        "conf/mfcc.conf",
    )

    private val GRAPH_FILES = listOf(
        "graph/HCLr.fst",
        "graph/Gr.fst",
        "graph/words.txt",
    )

    fun resolveModelDir(context: Context): File =
        resolveModelDirIn(context.filesDir)

    fun resolveModelDirIn(filesDir: File): File =
        File(File(filesDir, MODELS_ROOT_NAME), MODEL_FOLDER_NAME)

    fun isModelReady(context: Context): Boolean =
        runCatching { isModelReadyIn(context.filesDir) }.getOrDefault(false)

    fun isModelReadyIn(filesDir: File): Boolean =
        isModelLayoutValid(resolveModelDirIn(filesDir))

    /**
     * Pure layout check: Vosk needs the acoustic model, config and graph files.
     * A directory that merely exists (or an empty folder left by a bad extract) is not ready.
     */
    fun isModelLayoutValid(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val hasRequired = REQUIRED_MODEL_FILES.all { relative ->
            val file = File(dir, relative)
            file.isFile && file.length() > 0L
        }
        if (!hasRequired) return false
        val graphDir = File(dir, "graph")
        if (!graphDir.isDirectory) return false
        val hasGraph = GRAPH_FILES.any { relative ->
            val file = File(dir, relative)
            file.isFile && file.length() > 0L
        } || graphDir.listFiles()?.any { it.isFile && it.length() > 0L } == true
        if (!hasGraph) return false
        val amDir = File(dir, "am")
        return amDir.isDirectory && amDir.listFiles()?.any { it.isFile && it.length() > 0L } == true
    }

    fun countModelFiles(dir: File): Int =
        runCatching {
            dir.walkTopDown().count { it.isFile && it.length() > 0L }
        }.getOrDefault(0)

    /**
     * Installs from a user/downloaded zip file into internal storage.
     * Kept for the Antigravity/manual install flow; missing or corrupt zips return a
     * failure result instead of crashing.
     */
    suspend fun installZipToInternalStorage(
        context: Context,
        zipFile: File,
        overwrite: Boolean = false,
    ): VoskSetupResult = withContext(Dispatchers.IO) {
        installZipToDirectory(
            zipFile = zipFile,
            filesDir = context.filesDir,
            overwrite = overwrite,
        )
    }

    /**
     * First-boot / on-demand extraction of the bundled asset zip. Safe to call from a
     * background coroutine whenever the wake service starts.
     */
    suspend fun installBundledModelFromAssets(
        context: Context,
        overwrite: Boolean = false,
    ): VoskSetupResult = withContext(Dispatchers.IO) {
        val finalDir = resolveModelDir(context)
        if (!overwrite && isModelLayoutValid(finalDir)) {
            return@withContext VoskSetupResult(
                ok = true,
                modelDir = finalDir,
                status = "Vosk model ready (${countModelFiles(finalDir)} files).",
            )
        }

        val input: InputStream = runCatching {
            context.assets.open(ASSET_ZIP_PATH)
        }.getOrElse { err ->
            return@withContext VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Bundled Vosk model asset nahi mila ($ASSET_ZIP_PATH) — ${err.javaClass.simpleName}.",
            )
        }

        input.use { stream ->
            installZipStream(
                input = stream,
                filesDir = context.filesDir,
                overwrite = overwrite,
            )
        }
    }

    /**
     * Installs from a zip file on disk. All work is synchronous; wrap in IO dispatcher
     * when calling from the main thread.
     */
    fun installZipToDirectory(
        zipFile: File,
        filesDir: File,
        overwrite: Boolean = false,
    ): VoskSetupResult {
        if (!zipFile.exists() || !zipFile.isFile || zipFile.length() < MIN_ARCHIVE_BYTES) {
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Zip file open nahi ho saki ya corrupt/incomplete hai.",
            )
        }
        val openResult = runCatching { FileInputStream(zipFile).buffered() }
        val input = openResult.getOrElse {
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Zip file read nahi ho saki (${it.javaClass.simpleName}).",
            )
        }
        return input.use { stream ->
            installZipStream(stream, filesDir, overwrite)
        }
    }

    /**
     * Extracts a zip stream into a staging directory, validates the Vosk layout, then
     * replaces the final model directory. Zip-slip entries are rejected.
     */
    fun installZipStream(
        input: InputStream,
        filesDir: File,
        overwrite: Boolean = false,
    ): VoskSetupResult {
        val finalDir = resolveModelDirIn(filesDir)
        if (!overwrite && isModelLayoutValid(finalDir)) {
            return VoskSetupResult(
                ok = true,
                modelDir = finalDir,
                status = "Model ready.",
            )
        }

        val targetRoot = File(filesDir, MODELS_ROOT_NAME)
        if (!targetRoot.exists() && !targetRoot.mkdirs()) {
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Model folder ban nahi payi (storage issue).",
            )
        }

        val stagingDir = File(
            targetRoot,
            "staging_${System.currentTimeMillis()}_${System.nanoTime()}",
        )
        if (!stagingDir.mkdirs()) {
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Staging folder ban nahi payi.",
            )
        }

        var entryCount = 0
        var totalBytes = 0L

        val extractResult = runCatching {
            val canonicalRoot = stagingDir.canonicalPath + File.separator
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val rawName = entry.name.replace('\\', '/')
                    if (rawName.isBlank() || rawName.startsWith("/") || rawName.contains("..")) {
                        throw SecurityException("Invalid zip entry path.")
                    }
                    val outFile = File(stagingDir, rawName).canonicalFile
                    if (!outFile.path.startsWith(canonicalRoot) && outFile.path != stagingDir.canonicalPath) {
                        throw SecurityException("Invalid zip entry path.")
                    }
                    if (entry.isDirectory || rawName.endsWith("/")) {
                        if (!outFile.exists() && !outFile.mkdirs()) {
                            throw IllegalStateException("Directory create fail.")
                        }
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().buffered().use { out ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                totalBytes += read
                                if (totalBytes > MAX_EXTRACTED_BYTES) {
                                    throw SecurityException("Zip model bahut bada hai.")
                                }
                                out.write(buffer, 0, read)
                            }
                        }
                        entryCount++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        if (extractResult.isFailure || entryCount == 0) {
            stagingDir.deleteRecursively()
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Zip extract fail hua — dobara download karke try karein.",
            )
        }

        val sourceDir = resolveExtractedModelDir(stagingDir)
        if (sourceDir == null || !isModelLayoutValid(sourceDir)) {
            stagingDir.deleteRecursively()
            return VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Zip me Vosk model files (am/final.mdl, conf, graph) nahi mile — archive corrupt hai.",
            )
        }

        return runCatching {
            if (finalDir.exists()) finalDir.deleteRecursively()
            finalDir.parentFile?.mkdirs()
            sourceDir.copyRecursively(finalDir, overwrite = true)
            stagingDir.deleteRecursively()
            if (!isModelLayoutValid(finalDir)) {
                finalDir.deleteRecursively()
                VoskSetupResult(
                    ok = false,
                    modelDir = null,
                    status = "Model copy ke baad verify nahi hua — dobara try karein.",
                )
            } else {
                VoskSetupResult(
                    ok = true,
                    modelDir = finalDir,
                    status = "Vosk model ready (${countModelFiles(finalDir)} files).",
                )
            }
        }.getOrElse { err ->
            runCatching { stagingDir.deleteRecursively() }
            VoskSetupResult(
                ok = false,
                modelDir = null,
                status = "Model install fail hua (${err.javaClass.simpleName}).",
            )
        }
    }

    /**
     * Finds the actual model root inside the staging dir: zips normally contain a single
     * top-level `vosk-model-...` folder, but flat archives are also accepted.
     */
    internal fun resolveExtractedModelDir(stagingDir: File): File? {
        if (isModelLayoutValid(stagingDir)) return stagingDir
        val folders = stagingDir.listFiles()
            ?.filter { it.isDirectory }
            .orEmpty()
        val named = folders.firstOrNull {
            it.name.lowercase(Locale.ROOT).startsWith("vosk-model")
        }
        if (named != null && isModelLayoutValid(named)) return named
        return folders.firstOrNull { isModelLayoutValid(it) }
    }
}
