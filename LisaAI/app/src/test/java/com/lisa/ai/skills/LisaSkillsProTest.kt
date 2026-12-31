package com.lisa.ai.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LisaSkillsProTest {

    private val catalog = LisaProSkillManifestFactory.build150Skills()

    private fun idOf(title: String): String =
        catalog.first { it.title == title }.id

    private fun assetFile(): File {
        val candidates = listOf(
            File("src/main/assets/lisa_skills_manifest.json"),
            File("app/src/main/assets/lisa_skills_manifest.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Manifest asset not found from ${File(".").absolutePath}")
    }

    private fun engine(
        initialSkills: List<LisaProSkillDefinition> = catalog,
        initialEnabledIds: Set<String> = initialSkills
            .filter { it.defaultEnabled && it.risk != LisaProRisk.BLOCKED }
            .map { it.id }
            .toSet(),
        onRunner: (LisaProSkillDefinition, String, Boolean) -> LisaProHandlerResult = { skill, _, _ ->
            LisaProHandlerResult(true, "ran ${skill.id}")
        },
        baseAvailability: (LisaProSkillDefinition) -> LisaProSkillAvailability = {
            LisaProSkillAvailability.READY
        },
        onEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
        onUsage: (String, Long, Int) -> Unit = { _, _, _ -> },
        onCustomAdded: (LisaProSkillDefinition) -> Unit = { _ -> },
    ) = LisaProSkillsEngine(
        initialSkills = initialSkills,
        initialEnabledIds = initialEnabledIds,
        runner = LisaProSkillRunner { skill, payload, confirmed -> onRunner(skill, payload, confirmed) },
        baseAvailability = baseAvailability,
        onEnabledChange = onEnabledChange,
        onUsageRecorded = onUsage,
        onCustomSkillAdded = onCustomAdded,
    )

    // ---------------------------------------------------------------------
    // 150-skill manifest asset + loader/validator
    // ---------------------------------------------------------------------

    @Test
    fun assetManifestHasExactly150UniqueValidSkills() {
        val raw = assetFile().readText(Charsets.UTF_8)
        val parsed = LisaProSkillManifestCodec.parse(raw)
        val validation = LisaProSkillManifestValidator.validate(parsed)
        assertTrue("Validation errors: ${validation.errors}", validation.valid)
        assertEquals(150, parsed.skills.size)
        assertEquals(150, parsed.total)
        assertEquals(150, parsed.skills.map { it.id }.toSet().size)
        assertTrue(parsed.skills.all { it.triggers.isNotEmpty() && it.aliases.isNotEmpty() })
        assertTrue(parsed.skills.all { it.title.isNotBlank() })
        // All 14 categories are represented.
        assertEquals(14, parsed.skills.map { it.category }.toSet().size)
    }

    @Test
    fun assetManifestStaysInSyncWithKotlinFactoryFallback() {
        val parsed = LisaProSkillManifestCodec.parse(assetFile().readText(Charsets.UTF_8))
        assertEquals(catalog, parsed.skills)
        assertEquals(LisaProSkillManifestFactory.toJson(catalog), LisaProSkillManifestCodec.toJson(
            LisaProSkillManifest(schemaVersion = 1, total = 150, generatedAt = "built-in", skills = catalog),
        ))
    }

    @Test
    fun builtInCatalogHasExpectedCategoryDistribution() {
        val byCategory = catalog.groupBy { it.category }
        assertEquals(11, byCategory.getValue(LisaProSkillCategory.VOICE_CHAT).size)
        assertEquals(10, byCategory.getValue(LisaProSkillCategory.PAYMENTS).size)
        assertEquals(10, byCategory.getValue(LisaProSkillCategory.CONNECTORS).size)
        assertEquals(10, byCategory.getValue(LisaProSkillCategory.FUTURE_LAB).size)
        assertEquals(10, byCategory.getValue(LisaProSkillCategory.ADMIN_SYSTEM).size)
        assertEquals(150, byCategory.values.sumOf { it.size })
        // Every risk enum is a valid value and blocked skills are never enabled by default.
        assertTrue(catalog.all { it.risk in LisaProRisk.entries })
        assertTrue(catalog.filter { it.risk == LisaProRisk.BLOCKED }.all { !it.defaultEnabled })
    }

    @Test
    fun validatorRejectsDuplicatesBadIdsWrongCountAndBlockedEnabledByDefault() {
        val base = catalog.take(3)
        val duplicate = LisaProSkillManifestValidator.validate(
            LisaProSkillManifest(skills = base + base.first(), total = 4),
            requireExpectedCount = false,
        )
        assertFalse(duplicate.valid)
        assertTrue(duplicate.errors.any { it.contains("Duplicate skill id") })

        val badId = LisaProSkillManifestValidator.validate(
            LisaProSkillManifest(skills = listOf(base.first().copy(id = "Bad Id!"))),
            requireExpectedCount = false,
        )
        assertFalse(badId.valid)
        assertTrue(badId.errors.any { it.contains("Invalid skill id") })

        val blockedEnabled = base.first().copy(
            risk = LisaProRisk.BLOCKED,
            defaultEnabled = true,
        )
        val blocked = LisaProSkillManifestValidator.validate(
            LisaProSkillManifest(skills = listOf(blockedEnabled)),
            requireExpectedCount = false,
        )
        assertFalse(blocked.valid)
        assertTrue(blocked.errors.any { it.contains("Blocked skill") })

        val tooFew = LisaProSkillManifestValidator.validate(LisaProSkillManifest(skills = base))
        assertFalse(tooFew.valid)
        assertTrue(tooFew.errors.any { it.contains("Expected 150 skills") })
    }

    @Test
    fun codecRoundTripAndMalformedJsonFallback() {
        val manifest = LisaProSkillManifest(
            schemaVersion = 1,
            total = 2,
            generatedAt = "test",
            skills = catalog.take(2),
        )
        val roundTripped = LisaProSkillManifestCodec.parse(LisaProSkillManifestCodec.toJson(manifest))
        assertEquals(2, roundTripped.skills.size)
        assertEquals(manifest.skills, roundTripped.skills)
        assertEquals("test", roundTripped.generatedAt)
        assertNull(LisaProSkillManifestCodec.parseSafe("{not json"))
        assertTrue(LisaProSkillManifestCodec.parseSafe("{}")?.skills.isNullOrEmpty())
    }

    // ---------------------------------------------------------------------
    // Alias / Hindi-Hinglish matching with priority + confidence
    // ---------------------------------------------------------------------

    @Test
    fun matchSkillUnderstandsEnglishAndHinglishAliases() {
        val engine = engine()
        val wifi = engine.matchSkill("wifi kholo")
        assertNotNull(wifi)
        assertEquals("Wi-Fi Settings", wifi!!.skill.title)
        assertTrue(wifi.confidence >= 0.85f)

        val maps = engine.matchSkill("maps")
        assertEquals("Maps Navigation", maps?.skill?.title)
        assertTrue(maps!!.confidence >= 0.9f)

        val media = engine.matchSkill("gaana chalao")
        assertEquals("Media Play Pause", media?.skill?.title)

        val battery = engine.matchSkill("बैटरी")
        assertEquals("Battery Status", battery?.skill?.title)

        val wake = engine.matchSkill("wake up lisa")
        assertEquals("Wake Word Trigger", wake?.skill?.title)
    }

    @Test
    fun matchSkillByExactIdAndTitleAndCategoryFilter() {
        val engine = engine()
        val byId = engine.matchSkill("skill_001")
        assertEquals("Gemini Live Voice", byId?.skill?.title)
        assertEquals(1.0f, byId!!.confidence, 0.0001f)

        val byTitle = engine.matchSkill("OTP Shield")
        assertEquals(LisaProRisk.BLOCKED, byTitle?.skill?.risk)

        val filteredAway = engine.matchSkill("wifi", category = LisaProSkillCategory.PAYMENTS)
        assertNull(filteredAway)
        val filteredIn = engine.matchSkill("wifi", category = LisaProSkillCategory.MEDIA_DEVICE)
        assertEquals("Wi-Fi Settings", filteredIn?.skill?.title)
    }

    @Test
    fun matchSkillReturnsNullForUnrelatedOrBlankInput() {
        val engine = engine()
        assertNull(engine.matchSkill(""))
        assertNull(engine.matchSkill("   "))
        assertNull(engine.matchSkill("zzz random unmatched gibberish"))
    }

    @Test
    fun searchFindsByTitleIdAliasTriggerAndCategory() {
        val engine = engine()
        assertTrue(engine.search("otp").any { it.title == "OTP Shield" })
        assertTrue(engine.search("skill_012").any { it.title == "Living Avatar Rig" })
        assertTrue(engine.search("पढ़ाई").any { it.title == "Study Mode" })
        assertTrue(engine.search("voice").any { it.title == "Gemini Live Voice" })
        val payments = engine.search("", LisaProSkillCategory.PAYMENTS)
        assertEquals(10, payments.size)
        assertTrue(payments.all { it.category == LisaProSkillCategory.PAYMENTS })
    }

    // ---------------------------------------------------------------------
    // Safety + confirmation pipeline
    // ---------------------------------------------------------------------

    @Test
    fun sensitiveSecretsAreDetectedAndBlockedEvenWhenConfirmed() {
        assertTrue(LisaProSafetyGuard.containsSensitiveSecret("Mera OTP 482913 hai"))
        assertTrue(LisaProSafetyGuard.containsSensitiveSecret("482913 OTP"))
        assertTrue(LisaProSafetyGuard.containsSensitiveSecret("password: hello@123"))
        assertTrue(LisaProSafetyGuard.containsSensitiveSecret("मेरा पासवर्ड secret123"))
        assertFalse(LisaProSafetyGuard.containsSensitiveSecret("wifi kholo"))
        assertFalse(LisaProSafetyGuard.containsSensitiveSecret("maps me Delhi"))
        assertFalse(LisaProSafetyGuard.containsSensitiveSecret("battery kitni hai"))

        var runnerCalls = 0
        val engine = engine(onRunner = { _, _, _ ->
            runnerCalls++
            LisaProHandlerResult(true, "ok")
        })
        val result = engine.dispatch(
            skillId = idOf("Wi-Fi Settings"),
            payload = "Mera OTP 482913 hai",
            confirmed = true,
        )
        assertFalse(result.success)
        assertTrue(result.blocked)
        assertEquals(0, runnerCalls)
    }

    @Test
    fun blockedSkillsNeverExecuteEvenWithConfirmation() {
        var runnerCalls = 0
        val engine = engine(onRunner = { _, _, _ ->
            runnerCalls++
            LisaProHandlerResult(true, "should not run")
        })
        val otp = engine.dispatch(idOf("OTP Shield"), payload = "check", confirmed = true)
        assertFalse(otp.success)
        assertTrue(otp.blocked)
        assertEquals(0, runnerCalls)

        val password = engine.dispatch(idOf("Password Block"), confirmed = true)
        assertTrue(password.blocked)
        assertEquals(0, runnerCalls)

        // setEnabled must refuse to enable a blocked skill.
        assertFalse(engine.setEnabled(idOf("OTP Shield"), true))
        assertFalse(idOf("OTP Shield") in engine.enabledIds.value)
    }

    @Test
    fun confirmRiskSkillNeedsConfirmationThenExecutesOnceConfirmed() {
        var runnerCalls = 0
        val engine = engine(onRunner = { _, _, _ ->
            runnerCalls++
            LisaProHandlerResult(true, "opened")
        })
        val dialerId = idOf("Dialer Intent")

        val first = engine.dispatch(dialerId, payload = "9876543210", confirmed = false)
        assertFalse(first.success)
        assertTrue(first.requiresConfirmation)
        assertFalse(first.blocked)
        assertEquals(LisaProSkillsEngine.confirmationKey(dialerId), first.confirmationKey)
        assertEquals(0, runnerCalls)

        val confirmed = engine.dispatch(dialerId, payload = "9876543210", confirmed = true)
        assertTrue(confirmed.success)
        assertFalse(confirmed.requiresConfirmation)
        assertEquals(1, runnerCalls)
    }

    @Test
    fun disabledSkillIsBlockedBeforeRunnerAndUsage() {
        var runnerCalls = 0
        val engine = engine(onRunner = { _, _, _ ->
            runnerCalls++
            LisaProHandlerResult(true, "ok")
        })
        val wifiId = idOf("Wi-Fi Settings")
        assertTrue(engine.setEnabled(wifiId, false))
        assertFalse(wifiId in engine.enabledIds.value)

        val result = engine.dispatch(wifiId, payload = "wifi settings", confirmed = true)
        assertFalse(result.success)
        assertTrue(result.disabled)
        assertEquals(0, runnerCalls)
        assertNull(engine.usage.value[wifiId])
    }

    @Test
    fun safeSkillSkipsConfirmationAndRecordsUsageTelemetry() {
        val usageEvents = mutableListOf<Triple<String, Long, Int>>()
        val enabledEvents = mutableListOf<Pair<String, Boolean>>()
        val engine = engine(
            onEnabledChange = { id, enabled -> enabledEvents.add(id to enabled) },
            onUsage = { id, ts, count -> usageEvents.add(Triple(id, ts, count)) },
        )
        val wifiId = idOf("Wi-Fi Settings")
        val first = engine.dispatch(wifiId, payload = "wifi kholo", confirmed = false, nowMs = 1000L)
        val second = engine.dispatch(wifiId, payload = "wifi kholo", confirmed = false, nowMs = 2000L)
        assertTrue(first.success)
        assertTrue(second.success)
        val usage = engine.usage.value.getValue(wifiId)
        assertEquals(2, usage.useCount)
        assertEquals(2000L, usage.lastUsedAtMs)
        assertEquals(listOf(Triple(wifiId, 1000L, 1), Triple(wifiId, 2000L, 2)), usageEvents)

        engine.setEnabled(wifiId, false)
        engine.setEnabled(wifiId, true)
        assertEquals(listOf(wifiId to false, wifiId to true), enabledEvents)
    }

    @Test
    fun unknownSkillAndUnmatchedTextFailGracefully() {
        val engine = engine()
        val unknown = engine.dispatch("skill_999")
        assertFalse(unknown.success)
        assertFalse(unknown.blocked)
        assertTrue(unknown.message.contains("not found"))

        val noMatch = engine.dispatchText("kuch bhi random baat")
        assertFalse(noMatch.success)
        assertNull(noMatch.skillId)
        assertFalse(noMatch.requiresConfirmation)

        val matched = engine.dispatchText("wifi kholo", payload = "wifi kholo")
        assertTrue(matched.success)
        assertEquals("Wi-Fi Settings", matched.skillTitle)
        assertNotNull(matched.matchedBy)
        assertTrue(matched.confidence >= 0.85f)
    }

    @Test
    fun runnerExceptionBecomesFailureInsteadOfCrashing() {
        val engine = engine(onRunner = { _, _, _ -> error("boom") })
        val result = engine.dispatch(idOf("Wi-Fi Settings"), confirmed = true)
        assertFalse(result.success)
        assertTrue(result.message.contains("boom"))
    }

    // ---------------------------------------------------------------------
    // Truthful health status + custom skills
    // ---------------------------------------------------------------------

    @Test
    fun healthReflectsStubPendingConfirmBlockedAndDisabledTruthfully() {
        val wifiId = idOf("Wi-Fi Settings")
        val cameraFramingId = idOf("Camera Framing")
        val otpId = idOf("OTP Shield")
        val dialerId = idOf("Dialer Intent")
        val engine = engine(baseAvailability = { skill ->
            when (skill.id) {
                wifiId, dialerId -> LisaProSkillAvailability.READY
                cameraFramingId -> LisaProSkillAvailability.STUB
                else -> LisaProSkillAvailability.PENDING
            }
        })
        assertEquals(LisaProSkillHealth.READY, engine.healthOf(wifiId))
        assertEquals(LisaProSkillHealth.CONFIRM, engine.healthOf(dialerId))
        assertEquals(LisaProSkillHealth.STUB, engine.healthOf(cameraFramingId))
        assertEquals(LisaProSkillHealth.PENDING, engine.healthOf(idOf("Deep Research")))
        assertEquals(LisaProSkillHealth.BLOCKED, engine.healthOf(otpId))
        engine.setEnabled(wifiId, false)
        assertEquals(LisaProSkillHealth.DISABLED, engine.healthOf(wifiId))
        assertEquals(LisaProSkillHealth.DISABLED, engine.healthOf("does_not_exist"))
    }

    @Test
    fun customSkillCanBeAddedValidatedAndDispatchedWithConfirmation() {
        val added = mutableListOf<LisaProSkillDefinition>()
        val engine = engine(onCustomAdded = { added.add(it) })
        val custom = LisaProSkillDefinition(
            id = "my_custom_skill",
            title = "My Custom Skill",
            category = LisaProSkillCategory.ADMIN_SYSTEM,
            mode = LisaProExecutionMode.NATIVE,
            risk = LisaProRisk.CONFIRM,
            triggers = listOf("custom"),
            aliases = listOf("meri skill"),
            defaultEnabled = true,
        )
        val addResult = engine.addCustomSkill(custom)
        assertTrue(addResult.success)
        assertEquals(listOf("my_custom_skill"), added.map { it.id })
        assertTrue(engine.matchSkill("meri skill")?.skill?.id == "my_custom_skill")

        val pending = engine.dispatch("my_custom_skill", confirmed = false)
        assertTrue(pending.requiresConfirmation)
        val done = engine.dispatch("my_custom_skill", confirmed = true)
        assertTrue(done.success)

        // Duplicate and invalid custom skills are rejected.
        assertFalse(engine.addCustomSkill(custom).success)
        assertFalse(
            engine.addCustomSkill(
                custom.copy(id = "Bad Custom Id!", title = "Bad"),
            ).success,
        )
    }
}
