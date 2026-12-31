package com.lisa.ai.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaMarketIntegrityTest {

    private fun signedPlugin(
        id: String = "plugin-a",
        name: String = "Plugin A",
        version: String = "1.0.0",
        category: String = "skill",
        summary: String = "Summary",
        skillIds: List<String> = listOf("skill-a"),
    ): LisaMarketPlugin {
        val unsigned = LisaMarketPlugin(
            id = id,
            name = name,
            version = version,
            category = category,
            summary = summary,
            skillIds = skillIds,
            sha256 = "",
            verified = false,
        )
        return unsigned.copy(
            sha256 = LisaMarketIntegrity.digestFor(unsigned),
            verified = true,
        )
    }

    @Test
    fun `digest payload is stable and sha256 is 64 lowercase hex chars`() {
        val plugin = LisaMarketPlugin(
            id = "pack-call-guard",
            name = "Offline Call Guard",
            version = "1.0.0",
            category = "offline",
            summary = "Local call pick/cut triggers without network",
            skillIds = listOf("offline-call-control"),
            sha256 = "",
            verified = false,
        )
        val expectedPayload = listOf(
            "id=pack-call-guard",
            "name=Offline Call Guard",
            "version=1.0.0",
            "category=offline",
            "summary=Local call pick/cut triggers without network",
            "skillIds=offline-call-control",
        ).joinToString("\n")
        assertEquals(expectedPayload, LisaMarketIntegrity.pluginDigestPayload(plugin))

        val digest = LisaMarketIntegrity.digestFor(plugin)
        assertEquals(
            "0f6cd1b47dcd893625c003f9d6c3b16c062665015a475ba7d1209ffcdda86c04",
            digest,
        )
        assertTrue(LisaMarketIntegrity.isHexDigest(digest))
        assertEquals(64, digest.length)
    }

    @Test
    fun `strict verification accepts matching digest case-insensitively`() {
        val plugin = signedPlugin()
        assertTrue(LisaMarketIntegrity.verify(plugin))
        assertTrue(LisaMarketIntegrity.verify(plugin.copy(sha256 = plugin.sha256.uppercase())))
    }

    @Test
    fun `strict verification rejects mismatched or malformed digests`() {
        val plugin = signedPlugin()
        assertFalse(LisaMarketIntegrity.verify(plugin.copy(sha256 = "0".repeat(64))))
        assertFalse(LisaMarketIntegrity.verify(plugin.copy(sha256 = "g".repeat(64))))
        assertFalse(LisaMarketIntegrity.verify(plugin.copy(sha256 = "a".repeat(63))))
        assertFalse(LisaMarketIntegrity.verify(plugin.copy(sha256 = "a".repeat(65))))
        assertFalse(LisaMarketIntegrity.verify(plugin.copy(skillIds = listOf("other"))))
    }

    @Test
    fun `blank digests are allowed only when explicitly opted in`() {
        val blank = signedPlugin().copy(sha256 = "")
        assertFalse(LisaMarketIntegrity.verify(blank))
        assertTrue(LisaMarketIntegrity.verify(blank, allowBlankDigests = true))
    }

    @Test
    fun `default catalog uses blanks and is accepted only with explicit opt-in`() {
        val defaults = defaultLisaMarketCatalog()
        assertTrue(defaults.plugins.all { it.sha256.isEmpty() })
        assertTrue(verifyLisaMarketCatalog(defaults, allowBlankDigests = true).plugins.size == 2)
        assertTrue(verifyLisaMarketCatalog(defaults, allowBlankDigests = false).plugins.isEmpty())
    }

    @Test
    fun `parse catalog reads fields and forces verified false until checked`() {
        val signed = signedPlugin()
        val raw = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-31",
              "plugins": [
                {
                  "id": "${signed.id}",
                  "name": "${signed.name}",
                  "version": "${signed.version}",
                  "category": "${signed.category}",
                  "summary": "${signed.summary}",
                  "skillIds": ["${signed.skillIds.first()}", "  "],
                  "sha256": "${signed.sha256}",
                  "verified": true
                },
                { "id": " ", "name": "Ignored" }
              ]
            }
        """.trimIndent()

        val parsed = parseLisaMarketCatalog(raw)
        assertEquals(1, parsed.schemaVersion)
        assertEquals("2026-12-31", parsed.updatedAt)
        assertEquals(1, parsed.plugins.size)
        val plugin = parsed.plugins.first()
        assertEquals(signed.id, plugin.id)
        assertEquals(signed.sha256, plugin.sha256)
        assertEquals(listOf("skill-a"), plugin.skillIds)
        assertFalse("verified must be derived locally", plugin.verified)

        val verified = verifyLisaMarketCatalog(parsed)
        assertEquals(1, verified.plugins.size)
        assertTrue(verified.plugins.first().verified)
    }

    @Test
    fun `verify catalog filters tampered and blank entries and marks valid verified`() {
        val valid = signedPlugin(id = "good")
        val tampered = signedPlugin(id = "bad").copy(sha256 = "0".repeat(64))
        val nonHex = signedPlugin(id = "non-hex").copy(sha256 = "x".repeat(64))
        val catalog = LisaMarketCatalog(
            schemaVersion = 1,
            updatedAt = "2026-12-31",
            plugins = listOf(
                valid,
                tampered,
                nonHex,
                LisaMarketPlugin(id = "blank", name = "Blank", version = "1.0.0"),
            ),
        )

        val verified = verifyLisaMarketCatalog(catalog)
        assertEquals(listOf("good"), verified.plugins.map { it.id })
        assertTrue(verified.plugins.all { it.verified })
    }

    @Test
    fun `serialize and parse round trip preserves verified catalog`() {
        val catalog = LisaMarketCatalog(
            schemaVersion = 1,
            updatedAt = "2026-12-31",
            plugins = listOf(signedPlugin(id = "a"), signedPlugin(id = "b")),
        )
        val roundTripped = parseLisaMarketCatalog(serializeLisaMarketCatalog(catalog))
        assertEquals(
            catalog.copy(plugins = catalog.plugins.map { it.copy(verified = false) }),
            roundTripped,
        )
        val verified = verifyLisaMarketCatalog(roundTripped)
        assertEquals(2, verified.plugins.size)
        assertTrue(verified.plugins.all { it.verified })
    }
}
