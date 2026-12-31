package com.lisa.ai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class LisaVoskWakeSetupTest {

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun tempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile()

    private fun modelZipBytes(
        rootPrefix: String = "vosk-model-small-en-us-0.15/",
        includeRequired: Boolean = true,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            if (includeRequired) {
                zip.writeEntry("$rootPrefix" + "am/final.mdl", ByteArray(2048) { 7 })
                // Incompressible padding so even the tiny synthetic zip clears MIN_ARCHIVE_BYTES.
                val pad = ByteArray(4096).also { java.util.Random(42).nextBytes(it) }
                zip.writeEntry("$rootPrefix" + "am/pad.bin", pad)
                zip.writeEntry("$rootPrefix" + "conf/model.conf", "--config=model.conf".toByteArray())
                zip.writeEntry("$rootPrefix" + "conf/mfcc.conf", "--sample-frequency=16000".toByteArray())
                zip.writeEntry("$rootPrefix" + "graph/HCLr.fst", ByteArray(64) { 3 })
                zip.writeEntry("$rootPrefix" + "graph/Gr.fst", ByteArray(64) { 4 })
                zip.writeEntry("$rootPrefix" + "ivector/final.ie", ByteArray(32) { 1 })
                zip.writeEntry("$rootPrefix" + "README", "small model".toByteArray())
            } else {
                zip.writeEntry("$rootPrefix" + "README", "not a model".toByteArray())
            }
            extraEntries.forEach { (name, bytes) ->
                zip.writeEntry(name, bytes)
            }
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.writeEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private fun writeZipFile(dir: File, bytes: ByteArray): File =
        File(dir, "model.zip").apply { writeBytes(bytes) }

    // ---------------------------------------------------------------------
    // Model path + layout validation
    // ---------------------------------------------------------------------

    @Test
    fun modelPathResolvesToExpectedFilesDirLayout() {
        val filesDir = tempDir("lisa-vosk-path")
        val expected = File(filesDir, "vosk_models/vosk-model-small-en-us-0.15")
        assertEquals(expected, LisaVoskWakeSetup.resolveModelDirIn(filesDir))
        assertEquals(
            "vosk_models/vosk-model-small-en-us-0.15",
            LisaVoskWakeSetup.MODELS_ROOT_NAME + "/" + LisaVoskWakeSetup.MODEL_FOLDER_NAME,
        )
        filesDir.deleteRecursively()
    }

    @Test
    fun emptyOrPartialDirectoryIsNotReady() {
        val filesDir = tempDir("lisa-vosk-layout")
        val modelDir = LisaVoskWakeSetup.resolveModelDirIn(filesDir)
        assertFalse(LisaVoskWakeSetup.isModelReadyIn(filesDir))

        modelDir.mkdirs()
        assertFalse("Empty folder must not count as ready", LisaVoskWakeSetup.isModelReadyIn(filesDir))

        File(modelDir, "conf").mkdirs()
        File(modelDir, "conf/model.conf").writeText("x")
        File(modelDir, "conf/mfcc.conf").writeText("y")
        // Missing am/final.mdl + graph
        assertFalse(LisaVoskWakeSetup.isModelReadyIn(filesDir))

        File(modelDir, "am").mkdirs()
        File(modelDir, "am/final.mdl").writeBytes(ByteArray(64) { 1 })
        assertFalse("Missing graph files", LisaVoskWakeSetup.isModelReadyIn(filesDir))

        File(modelDir, "graph").mkdirs()
        File(modelDir, "graph/HCLr.fst").writeBytes(ByteArray(64) { 2 })
        assertTrue("Model layout with am/conf/graph is ready", LisaVoskWakeSetup.isModelReadyIn(filesDir))
        filesDir.deleteRecursively()
    }

    // ---------------------------------------------------------------------
    // Zip install
    // ---------------------------------------------------------------------

    @Test
    fun validNestedZipInstallsAndBecomesReady() {
        val filesDir = tempDir("lisa-vosk-install")
        val zipDir = tempDir("lisa-vosk-zip")
        val zipFile = writeZipFile(zipDir, modelZipBytes())

        val result = LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir)

        assertTrue(result.ok)
        assertNotNull(result.modelDir)
        assertEquals(LisaVoskWakeSetup.resolveModelDirIn(filesDir), result.modelDir)
        assertTrue(LisaVoskWakeSetup.isModelReadyIn(filesDir))
        assertTrue(File(result.modelDir!!, "am/final.mdl").isFile)
        assertTrue(File(result.modelDir!!, "graph/Gr.fst").isFile)
        assertTrue(result.status.contains("ready", ignoreCase = true))
        assertTrue(
            "Staging folder should be cleaned up",
            File(filesDir, "vosk_models").listFiles().orEmpty().none { it.name.startsWith("staging_") },
        )
        filesDir.deleteRecursively()
        zipDir.deleteRecursively()
    }

    @Test
    fun flatZipWithoutTopFolderAlsoInstalls() {
        val filesDir = tempDir("lisa-vosk-flat")
        val zipDir = tempDir("lisa-vosk-flat-zip")
        val zipFile = writeZipFile(zipDir, modelZipBytes(rootPrefix = ""))

        val result = LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir)

        assertTrue(result.ok)
        assertTrue(LisaVoskWakeSetup.isModelReadyIn(filesDir))
        filesDir.deleteRecursively()
        zipDir.deleteRecursively()
    }

    @Test
    fun existingReadyModelIsReusedUnlessOverwriteRequested() {
        val filesDir = tempDir("lisa-vosk-reuse")
        val zipDir = tempDir("lisa-vosk-reuse-zip")
        val zipFile = writeZipFile(zipDir, modelZipBytes())

        assertTrue(LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir).ok)
        val modelDir = LisaVoskWakeSetup.resolveModelDirIn(filesDir)
        val marker = File(modelDir, "keep_me.txt").apply { writeText("old") }

        val reused = LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir, overwrite = false)
        assertTrue(reused.ok)
        assertEquals("Model ready.", reused.status)
        assertTrue("Without overwrite existing files stay intact", marker.exists())

        val overwritten = LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir, overwrite = true)
        assertTrue(overwritten.ok)
        assertFalse("Overwrite should replace the model folder", marker.exists())

        filesDir.deleteRecursively()
        zipDir.deleteRecursively()
    }

    @Test
    fun missingTinyAndCorruptZipsFailWithoutCrashing() {
        val filesDir = tempDir("lisa-vosk-bad")

        val missing = LisaVoskWakeSetup.installZipToDirectory(
            File(filesDir, "nope.zip"),
            filesDir,
        )
        assertFalse(missing.ok)
        assertNull(missing.modelDir)
        assertTrue(missing.status.isNotBlank())

        val tiny = File(filesDir, "tiny.zip").apply { writeBytes(ByteArray(200) { 1 }) }
        val tinyResult = LisaVoskWakeSetup.installZipToDirectory(tiny, filesDir)
        assertFalse(tinyResult.ok)
        assertNull(tinyResult.modelDir)

        val corrupt = File(filesDir, "corrupt.zip").apply { writeBytes(ByteArray(4096) { 0x5A }) }
        val corruptResult = LisaVoskWakeSetup.installZipToDirectory(corrupt, filesDir)
        assertFalse(corruptResult.ok)
        assertNull(corruptResult.modelDir)
        assertFalse(LisaVoskWakeSetup.isModelReadyIn(filesDir))

        filesDir.deleteRecursively()
    }

    @Test
    fun zipWithValidStructureButMissingModelFilesIsRejected() {
        val filesDir = tempDir("lisa-vosk-wrongcontent")
        val zipDir = tempDir("lisa-vosk-wrongcontent-zip")
        val zipFile = writeZipFile(zipDir, modelZipBytes(includeRequired = false))

        val result = LisaVoskWakeSetup.installZipToDirectory(zipFile, filesDir)

        assertFalse(result.ok)
        assertNull(result.modelDir)
        assertFalse(LisaVoskWakeSetup.isModelReadyIn(filesDir))
        assertTrue(
            "No leftover staging/final folders",
            File(filesDir, "vosk_models").listFiles().orEmpty().isEmpty(),
        )
        filesDir.deleteRecursively()
        zipDir.deleteRecursively()
    }

    @Test
    fun zipSlipEntryIsRejectedAndNothingEscapes() {
        val filesDir = tempDir("lisa-vosk-slip")
        val evilTarget = File(filesDir, "evil.txt")
        val bytes = modelZipBytes(
            extraEntries = mapOf("../evil.txt" to "pwned".toByteArray()),
        )

        val result = LisaVoskWakeSetup.installZipStream(
            ByteArrayInputStream(bytes),
            filesDir,
        )

        assertFalse(result.ok)
        assertNull(result.modelDir)
        assertFalse("Zip-slip payload must not be written outside staging", evilTarget.exists())
        assertFalse(LisaVoskWakeSetup.isModelReadyIn(filesDir))
        filesDir.deleteRecursively()
    }

    // ---------------------------------------------------------------------
    // Wake phrase matching
    // ---------------------------------------------------------------------

    @Test
    fun matcherDetectsHeyLisaAndBareLisaOnlyOnWholeWords() {
        assertTrue(LisaWakeMatcher.hasHeyLisa("hey lisa"))
        assertTrue(LisaWakeMatcher.hasHeyLisa("Hey, Lisa!"))
        assertTrue(LisaWakeMatcher.hasHeyLisa("HEY   LISA"))
        assertTrue(LisaWakeMatcher.hasLisa("hey lisa"))
        assertTrue(LisaWakeMatcher.hasLisa("lisa"))
        assertTrue(LisaWakeMatcher.hasLisa("lisa kya kar rahi ho"))
        assertFalse(LisaWakeMatcher.hasLisa("blanket"))
        assertFalse(LisaWakeMatcher.hasLisa("analisa"))
        assertFalse(LisaWakeMatcher.hasLisa(""))
        assertFalse(LisaWakeMatcher.hasLisa("   "))
        assertFalse(LisaWakeMatcher.hasHeyLisa("lisa"))
        assertFalse(LisaWakeMatcher.hasHeyLisa("hey"))
        assertFalse(LisaWakeMatcher.hasHeyLisa("hey lis"))
    }

    @Test
    fun parseTranscriptHandlesFinalPartialAndMalformedJson() {
        assertEquals(
            "hey lisa",
            LisaVoskWakeDetector.parseTranscript("""{"text" : "hey lisa"}""", "text"),
        )
        assertEquals(
            "hey lisa",
            LisaVoskWakeDetector.parseTranscript("""{"partial" : "hey lisa"}""", "partial"),
        )
        assertEquals("", LisaVoskWakeDetector.parseTranscript("""{"text":""}""", "text"))
        assertEquals("", LisaVoskWakeDetector.parseTranscript("not json", "text"))
        assertEquals("", LisaVoskWakeDetector.parseTranscript(null, "text"))
        assertEquals("", LisaVoskWakeDetector.parseTranscript("", "partial"))
        assertEquals("", LisaVoskWakeDetector.parseTranscript("""{"partial":"hi"}""", "text"))
    }

    // ---------------------------------------------------------------------
    // Sensitivity + cooldown debounce
    // ---------------------------------------------------------------------

    @Test
    fun mediumSensitivityTriggersOnlyOnFinalTranscripts() {
        val gate = LisaWakeTriggerGate(
            LisaWakeSettings(sensitivity = LisaWakeSensitivity.MEDIUM),
        )
        val partial = gate.evaluate("hey lisa", isFinal = false, nowMs = 1_000L)
        assertNull(partial)

        val bare = gate.evaluate("lisa sun rahi ho", isFinal = true, nowMs = 2_000L)
        assertNotNull(bare)
        assertEquals("Lisa", bare!!.keyword)
        assertEquals(1.0f, bare.confidence, 0.0001f)
    }

    @Test
    fun highSensitivityAcceptsPartialLisaWhileLowNeedsFullPhrase() {
        val high = LisaWakeTriggerGate(
            LisaWakeSettings(
                sensitivity = LisaWakeSensitivity.HIGH,
                cooldownEnabled = false,
            ),
        )
        val partial = high.evaluate("hey lisa", isFinal = false, nowMs = 100L)
        assertNotNull(partial)
        assertEquals("Hey Lisa", partial!!.keyword)
        assertEquals(0.8f, partial.confidence, 0.0001f)
        assertNull(high.evaluate("hey lis", isFinal = false, nowMs = 200L))
        assertNull(high.evaluate("blanket", isFinal = false, nowMs = 300L))

        val low = LisaWakeTriggerGate(
            LisaWakeSettings(sensitivity = LisaWakeSensitivity.LOW),
        )
        assertNull(low.evaluate("lisa", isFinal = true, nowMs = 100L))
        assertNull(low.evaluate("hey lisa", isFinal = false, nowMs = 200L))
        val phrase = low.evaluate("hey lisa", isFinal = true, nowMs = 300L)
        assertNotNull(phrase)
        assertEquals("Hey Lisa", phrase!!.keyword)
    }

    @Test
    fun cooldownDebouncesRepeatedWakesAndAllowsAfterWindow() {
        val gate = LisaWakeTriggerGate(
            LisaWakeSettings(
                sensitivity = LisaWakeSensitivity.MEDIUM,
                cooldownEnabled = true,
                cooldownMs = 3500L,
            ),
        )
        assertTrue(gate.shouldTrigger("hey lisa", isFinal = true, nowMs = 10_000L))
        assertFalse("Within cooldown must be debounced", gate.shouldTrigger("lisa", true, 10_500L))
        assertFalse("Still within cooldown", gate.shouldTrigger("hey lisa", true, 13_499L))
        assertTrue("At cooldown boundary trigger is allowed", gate.shouldTrigger("hey lisa", true, 13_500L))
        assertFalse("Cooldown restarts after trigger", gate.shouldTrigger("lisa", true, 14_000L))
        assertTrue(gate.shouldTrigger("lisa", true, 17_000L))

        gate.reset()
        assertTrue("Reset clears cooldown window", gate.shouldTrigger("hey lisa", true, 17_100L))
    }

    @Test
    fun cooldownDisabledAllowsImmediateBackToBackTriggersAndSettingsUpdate() {
        val gate = LisaWakeTriggerGate(
            LisaWakeSettings(
                sensitivity = LisaWakeSensitivity.MEDIUM,
                cooldownEnabled = false,
            ),
        )
        assertTrue(gate.shouldTrigger("hey lisa", true, 5_000L))
        assertTrue(gate.shouldTrigger("hey lisa", true, 5_000L))
        assertTrue(gate.shouldTrigger("lisa", true, 5_100L))

        gate.updateSettings(
            LisaWakeSettings(
                sensitivity = LisaWakeSensitivity.LOW,
                cooldownEnabled = false,
            ),
        )
        assertFalse("Updated LOW sensitivity rejects bare lisa", gate.shouldTrigger("lisa", true, 5_200L))
        assertTrue("Updated LOW sensitivity accepts hey lisa", gate.shouldTrigger("hey lisa", true, 5_300L))
    }

    @Test
    fun sensitivityFromNameFallsBackToMedium() {
        assertEquals(LisaWakeSensitivity.LOW, LisaWakeSensitivity.fromName("low"))
        assertEquals(LisaWakeSensitivity.HIGH, LisaWakeSensitivity.fromName(" HIGH "))
        assertEquals(LisaWakeSensitivity.MEDIUM, LisaWakeSensitivity.fromName(null))
        assertEquals(LisaWakeSensitivity.MEDIUM, LisaWakeSensitivity.fromName("unknown"))
    }

    // ---------------------------------------------------------------------
    // Bundled asset + manifest constants
    // ---------------------------------------------------------------------

    private fun locateProjectFile(relativePath: String): File? {
        val starts = listOf(File("."), File(".."), File("../.."))
        for (start in starts) {
            var dir: File? = start.absoluteFile
            repeat(5) {
                if (dir != null) {
                    val candidate = File(dir, relativePath)
                    if (candidate.exists()) return candidate
                    dir = dir.parentFile
                }
            }
        }
        return null
    }

    @Test
    fun bundledVoskAssetExistsAndHasValidModelLayout() {
        val asset = locateProjectFile("app/src/main/assets/${LisaVoskWakeSetup.ASSET_ZIP_PATH}")
        assertNotNull("Bundled Vosk zip asset missing", asset)
        assertTrue("Bundled zip should be a real model (>10 MB)", asset!!.length() > 10L * 1024L * 1024L)

        ZipFile(asset).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertTrue(names.contains("vosk-model-small-en-us-0.15/am/final.mdl"))
            assertTrue(names.contains("vosk-model-small-en-us-0.15/conf/model.conf"))
            assertTrue(names.contains("vosk-model-small-en-us-0.15/conf/mfcc.conf"))
            assertTrue(names.contains("vosk-model-small-en-us-0.15/graph/HCLr.fst"))
            assertTrue(names.contains("vosk-model-small-en-us-0.15/graph/Gr.fst"))
            val finalMdl = zip.getEntry("vosk-model-small-en-us-0.15/am/final.mdl")
            assertTrue(finalMdl.size > 1_000_000L)
        }
    }

    @Test
    fun manifestKeepsMicAndWakeForegroundServiceDeclarations() {
        val manifest = locateProjectFile("app/src/main/AndroidManifest.xml")
        assertNotNull(manifest)
        val text = manifest!!.readText()
        assertTrue(text.contains("android.permission.RECORD_AUDIO"))
        assertTrue(text.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(text.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(text.contains(".voice.LisaWakeForegroundService"))
        assertTrue(text.contains("""android:foregroundServiceType="microphone""""))
    }
}
