package com.lisa.ai.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaSkillsIntegrityTest {

    private fun signedItem(
        id: String = "skill-a",
        name: String = "Skill A",
        version: String = "1.0.0",
        summary: String = "Summary",
        promptHint: String = "Hint",
        enabledByDefault: Boolean = true,
    ): LisaSkillItem {
        val unsigned = LisaSkillItem(
            id = id,
            name = name,
            version = version,
            sha256 = "",
            summary = summary,
            promptHint = promptHint,
            enabledByDefault = enabledByDefault,
        )
        return unsigned.copy(sha256 = LisaSkillIntegrity.digestFor(unsigned))
    }

    @Test
    fun `digest payload is stable and sha256 is 64 lowercase hex chars`() {
        val item = LisaSkillItem(
            id = "offline-call-control",
            name = "Offline Call Control",
            version = "1.0.0",
            sha256 = "",
            summary = "Pick/cut calls locally without internet",
            promptHint = "Prefer local call control when asked to pick or cut calls.",
            enabledByDefault = true,
        )
        val expectedPayload = listOf(
            "id=offline-call-control",
            "name=Offline Call Control",
            "version=1.0.0",
            "summary=Pick/cut calls locally without internet",
            "promptHint=Prefer local call control when asked to pick or cut calls.",
            "enabledByDefault=true",
        ).joinToString("\n")
        assertEquals(expectedPayload, LisaSkillIntegrity.skillDigestPayload(item))

        val digest = LisaSkillIntegrity.digestFor(item)
        assertEquals(
            "991b87b307238f88b8bf536d1d65686f797e6b88e58e3c0907b059b931805ab4",
            digest,
        )
        assertTrue(LisaSkillIntegrity.isHexDigest(digest))
        assertEquals(64, digest.length)
    }

    @Test
    fun `strict verification accepts matching digest case-insensitively`() {
        val item = signedItem()
        assertTrue(LisaSkillIntegrity.verify(item))
        assertTrue(LisaSkillIntegrity.verify(item.copy(sha256 = item.sha256.uppercase())))
    }

    @Test
    fun `strict verification rejects mismatched or malformed digests`() {
        val item = signedItem()
        assertFalse(LisaSkillIntegrity.verify(item.copy(sha256 = "0".repeat(64))))
        assertFalse(LisaSkillIntegrity.verify(item.copy(sha256 = "z".repeat(64))))
        assertFalse(LisaSkillIntegrity.verify(item.copy(sha256 = "a".repeat(63))))
        assertFalse(LisaSkillIntegrity.verify(item.copy(sha256 = "a".repeat(65))))
        assertFalse(LisaSkillIntegrity.verify(item.copy(sha256 = "0x" + "a".repeat(62))))
        assertFalse(LisaSkillIntegrity.verify(item.copy(summary = "tampered")))
    }

    @Test
    fun `blank digests are allowed only when explicitly opted in`() {
        val blank = signedItem().copy(sha256 = "")
        assertFalse(LisaSkillIntegrity.verify(blank))
        assertFalse(LisaSkillIntegrity.verify(blank, allowBlankDigests = false))
        assertTrue(LisaSkillIntegrity.verify(blank, allowBlankDigests = true))
    }

    @Test
    fun `default manifest uses blanks and is accepted only with explicit opt-in`() {
        val defaults = defaultLisaSkillsManifest()
        assertTrue(defaults.skills.all { it.sha256.isEmpty() })
        assertTrue(verifyLisaSkillsManifest(defaults, allowBlankDigests = true).skills.size == 2)
        assertTrue(verifyLisaSkillsManifest(defaults, allowBlankDigests = false).skills.isEmpty())
    }

    @Test
    fun `parse manifest reads fields and skips entries without id`() {
        val signed = signedItem()
        val raw = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-31",
              "skills": [
                {
                  "id": "${signed.id}",
                  "name": "${signed.name}",
                  "version": "${signed.version}",
                  "sha256": "${signed.sha256}",
                  "summary": "${signed.summary}",
                  "promptHint": "${signed.promptHint}",
                  "enabledByDefault": true
                },
                { "id": "   ", "name": "Ignored" },
                { "name": "No id" }
              ]
            }
        """.trimIndent()

        val parsed = parseLisaSkillsManifest(raw)
        assertEquals(1, parsed.schemaVersion)
        assertEquals("2026-12-31", parsed.updatedAt)
        assertEquals(1, parsed.skills.size)
        assertEquals(signed, parsed.skills.first())
        assertEquals(1, verifyLisaSkillsManifest(parsed).skills.size)
    }

    @Test
    fun `verify manifest filters invalid entries and keeps valid ones`() {
        val valid = signedItem(id = "good")
        val tampered = signedItem(id = "bad").copy(version = "9.9.9")
        val manifest = LisaSkillsManifest(
            schemaVersion = 1,
            updatedAt = "2026-12-31",
            skills = listOf(
                valid,
                tampered,
                LisaSkillItem(id = "no-hash", name = "No Hash", version = "1.0.0", sha256 = ""),
            ),
        )

        val verified = verifyLisaSkillsManifest(manifest)
        assertEquals(listOf("good"), verified.skills.map { it.id })
    }

    @Test
    fun `serialize and parse round trip preserves verified manifest`() {
        val manifest = LisaSkillsManifest(
            schemaVersion = 1,
            updatedAt = "2026-12-31",
            skills = listOf(signedItem(id = "a"), signedItem(id = "b", enabledByDefault = false)),
        )
        val roundTripped = parseLisaSkillsManifest(serializeLisaSkillsManifest(manifest))
        assertEquals(manifest, roundTripped)
        assertEquals(2, verifyLisaSkillsManifest(roundTripped).skills.size)
    }
}
