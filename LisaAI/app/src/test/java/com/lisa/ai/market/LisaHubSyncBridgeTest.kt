package com.lisa.ai.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LisaHubSyncBridgeTest {

    @Test
    fun `bridge points at the public Lisa hub repos`() {
        assertEquals(
            "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-skills-hub/main/manifest.json",
            LisaHubSyncBridge.SKILLS_MANIFEST_URL,
        )
        assertEquals(
            "https://raw.githubusercontent.com/akashtyagi534-tech/lisa-plugin-market/main/catalog.json",
            LisaHubSyncBridge.PLUGIN_CATALOG_URL,
        )
    }

    @Test
    fun `bridge accepts verified skill manifest and rejects tampered entries`() {
        val valid = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-31",
              "skills": [
                {
                  "id": "offline-call-control",
                  "name": "Offline Call Control",
                  "version": "1.0.0",
                  "sha256": "991b87b307238f88b8bf536d1d65686f797e6b88e58e3c0907b059b931805ab4",
                  "summary": "Pick/cut calls locally without internet",
                  "promptHint": "Prefer local call control when asked to pick or cut calls.",
                  "enabledByDefault": true
                }
              ]
            }
        """.trimIndent()

        val verified = LisaHubSyncBridge.verifySkillsManifestJson(valid)
        assertNotNull(verified)
        assertEquals(1, com.lisa.ai.skills.parseLisaSkillsManifest(verified!!).skills.size)

        val tampered = valid.replace(
            "991b87b307238f88b8bf536d1d65686f797e6b88e58e3c0907b059b931805ab4",
            "0".repeat(64),
        )
        assertNull(LisaHubSyncBridge.verifySkillsManifestJson(tampered))
        assertNull(LisaHubSyncBridge.verifySkillsManifestJson(null))
    }

    @Test
    fun `bridge accepts verified plugin catalog and rejects tampered entries`() {
        val valid = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-31",
              "plugins": [
                {
                  "id": "pack-call-guard",
                  "name": "Offline Call Guard",
                  "version": "1.0.0",
                  "category": "offline",
                  "summary": "Local call pick/cut triggers without network",
                  "skillIds": ["offline-call-control"],
                  "sha256": "0f6cd1b47dcd893625c003f9d6c3b16c062665015a475ba7d1209ffcdda86c04",
                  "verified": true
                }
              ]
            }
        """.trimIndent()

        val verified = LisaHubSyncBridge.verifyPluginCatalogJson(valid)
        assertNotNull(verified)
        assertEquals(1, parseLisaMarketCatalog(verified!!).plugins.size)

        val tampered = valid.replace(
            "0f6cd1b47dcd893625c003f9d6c3b16c062665015a475ba7d1209ffcdda86c04",
            "0".repeat(64),
        )
        assertNull(LisaHubSyncBridge.verifyPluginCatalogJson(tampered))
        assertNull(LisaHubSyncBridge.verifyPluginCatalogJson(""))
    }
}
