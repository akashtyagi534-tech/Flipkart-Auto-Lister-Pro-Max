package com.lisa.ai.voice

import android.content.ContextWrapper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LisaWakePackValidatorTest {

    @Test
    fun inspect_returnsNotReadyWhenFilesMissing() {
        val tempDir = Files.createTempDirectory("lisa-wake-empty").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = tempDir
        }

        val report = LisaWakePackValidator.inspect(context)

        assertFalse(report.ready)
        assertTrue(report.detectedFiles.isEmpty())
        tempDir.deleteRecursively()
    }

    @Test
    fun inspect_detectsLocalModelFileInFilesDir() {
        val tempDir = Files.createTempDirectory("lisa-wake-files").toFile()
        val modelDir = File(tempDir, "wake_models/lisa").apply { mkdirs() }
        File(modelDir, "hey_lisa.onnx").writeBytes(byteArrayOf(1, 2, 3, 4))

        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = tempDir
        }

        val report = LisaWakePackValidator.inspect(context)

        assertTrue(report.ready)
        assertTrue(report.detectedFiles.contains("hey_lisa.onnx"))
        tempDir.deleteRecursively()
    }
}
