package com.lisa.ai.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the Lisa-only branding requirement:
 * no legacy brand names may appear in app source, resources or README.
 */
class LisaBrandingGuardTest {

    // Legacy names are assembled in parts so even test sources stay clean.
    private val forbidden = Regex(
        "(?i)\\b" + "ma" + "ya\\b|get" + "ma" + "ya" + "|\\bhun" + "ter\\b|hun" + "ter ai",
    )

    private fun projectRoot(): File {
        val candidates = listOf(File("."), File(".."), File("../.."))
        candidates.forEach { start ->
            var dir: File? = start.absoluteFile
            repeat(5) {
                if (dir != null && File(dir, "app/src/main").isDirectory) return dir!!
                dir = dir?.parentFile
            }
        }
        error("Could not locate LisaAI project root from ${File(".").absolutePath}")
    }

    private fun scanFiles(): List<Pair<String, String>> {
        val root = projectRoot()
        val files = buildList {
            addAll(File(root, "app/src/main").walkTopDown().filter { it.isFile })
            File(root, "README.md").takeIf { it.isFile }?.let { add(it) }
        }
        return files
            .filter { it.extension in setOf("kt", "xml", "md", "json") }
            .map { file ->
                file.relativeTo(root).path to file.readText(Charsets.UTF_8)
            }
    }

    @Test
    fun `forbidden legacy brand names are absent from source and docs`() {
        val hits = scanFiles().flatMap { (path, text) ->
            text.lineSequence().mapIndexedNotNull { index, line ->
                if (forbidden.containsMatchIn(line)) "$path:${index + 1}: $line" else null
            }.toList()
        }
        assertTrue(
            "Legacy branding found:\n" + hits.joinToString("\n"),
            hits.isEmpty(),
        )
    }

    @Test
    fun `lisa branding strings are present`() {
        val allText = scanFiles().joinToString("\n") { it.second }
        assertTrue(allText.contains("Lisa AI"))
        assertTrue(allText.contains("Tumhari AI. Tumhari awaaz."))
        assertTrue(allText.contains("Chalo, shuru karte hain"))
        assertTrue(allText.contains("Lisa ke rules"))
        assertTrue(allText.contains("Games with Lisa"))
    }
}
