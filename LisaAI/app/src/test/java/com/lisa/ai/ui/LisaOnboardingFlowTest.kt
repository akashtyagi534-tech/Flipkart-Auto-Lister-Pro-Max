package com.lisa.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaOnboardingFlowTest {

    @Test
    fun `onboarding stages stay in expected order`() {
        assertEquals(
            listOf("Splash", "ApiKey", "CorePermissions", "SystemPermissions", "Home"),
            LisaOnboardingStage.entries.map { it.name },
        )
    }

    @Test
    fun `api key validator classifies empty invalid and valid keys`() {
        assertEquals(LisaApiKeyState.Empty, LisaApiKeyValidator.validate("   "))
        assertEquals(LisaApiKeyState.Invalid, LisaApiKeyValidator.validate("not-a-key"))
        assertEquals(LisaApiKeyState.Invalid, LisaApiKeyValidator.validate("AIza short"))
        assertEquals(
            LisaApiKeyState.Valid,
            LisaApiKeyValidator.validate("AIzaSyA1234567890abcdefghijklmnopqrs"),
        )
        assertEquals(
            "Ye key chal rahi hai. Save dabao.",
            LisaApiKeyValidator.message(LisaApiKeyState.Valid),
        )
        assertEquals(null, LisaApiKeyValidator.message(LisaApiKeyState.Empty))
    }

    @Test
    fun `splash capability ring exposes all seven actions`() {
        assertEquals(7, lisaSplashCapabilities.size)
        val labels = lisaSplashCapabilities.map { it.label }
        assertTrue(labels.containsAll(listOf("Call", "WhatsApp", "YouTube", "Alarm", "Phone chalana", "Gaane", "Yaad dilana")))
    }

    @Test
    fun `license key validation and free minute formatting`() {
        assertTrue(LisaLicenseKeys.isValidKey("lisa-abcd-1234-efgh"))
        assertTrue(LisaLicenseKeys.isValidKey("LISA-ABCD-1234-EFGH"))
        assertFalse(LisaLicenseKeys.isValidKey("LISA-123"))
        assertFalse(LisaLicenseKeys.isValidKey("OTHER-ABCD-1234-EFGH"))
        assertEquals("LISA-ABCD-1234-EFGH", LisaLicenseKeys.normalize(" lisa-abcd-1234-efgh "))

        assertEquals("Free mode • aaj 10:00 min baaki", LisaLicenseKeys.bannerLabel(false, 600))
        assertEquals("Lisa Pro • unlimited baat", LisaLicenseKeys.bannerLabel(true, 0))
        assertEquals(0, LisaLicenseKeys.remainingAfterConsume(590, 30))
        assertEquals(440, LisaLicenseKeys.remainingAfterConsume(100, 60))
    }

    @Test
    fun `update model compares semantic versions`() {
        assertTrue(LisaUpdateModel.compareVersions("1.1.0", "1.0.0") > 0)
        assertTrue(LisaUpdateModel.compareVersions("1.0.0", "1.1.0") < 0)
        assertEquals(0, LisaUpdateModel.compareVersions("v1.0.0", "1.0"))
        assertTrue(LisaUpdateModel.compareVersions("1.10.0", "1.9.9") > 0)
    }

    @Test
    fun `update prompt shows once per newer pending version`() {
        assertTrue(LisaUpdateModel.shouldShow("1.0.0", "1.1.0", null))
        assertFalse(LisaUpdateModel.shouldShow("1.0.0", "1.1.0", "1.1.0"))
        assertFalse(LisaUpdateModel.shouldShow("1.0.0", "1.0.0", null))
        assertFalse(LisaUpdateModel.shouldShow("1.0.0", null, null))
        assertFalse(LisaUpdateModel.shouldShow("1.2.0", "1.1.0", null))

        assertEquals("1.1.0", LisaUpdateModel.pickPendingVersion("1.0.0", null, false))
        assertEquals("1.2.0", LisaUpdateModel.pickPendingVersion("1.0.0", "1.2.0", false))
        assertEquals(null, LisaUpdateModel.pickPendingVersion("1.0.0", null, true))
        assertEquals(null, LisaUpdateModel.pickPendingVersion("1.1.0", null, false))
    }

    @Test
    fun `update prompt copy matches install flow`() {
        val info = LisaUpdateInfo(currentVersion = "1.0.0", latestVersion = "1.1.0")
        assertTrue(info.isAvailable)
        assertEquals("Lisa v1.1.0 ready hai", info.title)
        assertTrue(info.body.contains("Install dabao"))
        assertTrue(info.body.contains("Data, memories aur license"))
        assertTrue(info.downloadUrl.contains("lisaai-latest"))
    }

    @Test
    fun `drawer exposes grouped Lisa actions`() {
        assertEquals(
            listOf("", "KAAM-KAAJ", "SYSTEM", "AUR"),
            LisaDrawerSection.entries.map { it.title },
        )
        val labels = LisaDrawerAction.entries.associate { it.name to it.label }
        assertEquals("Games with Lisa", labels["GAMES"])
        assertEquals("Lisa ke rules", labels["LISA_RULES"])
        assertEquals("PC ⇄ Phone", labels["PC_PHONE"])
        assertEquals("Meri photos", labels["MERI_PHOTOS"])
        assertEquals("Upgrade", labels["UPGRADE"])
        LisaDrawerSection.entries.forEach { section ->
            assertTrue(
                "Section ${section.name} should not be empty",
                LisaDrawerAction.entries.any { it.section == section },
            )
        }
        assertTrue(
            LisaDrawerAction.entries.any { it.section == LisaDrawerSection.WORK && it == LisaDrawerAction.ACCESSIBILITY },
        )
        assertTrue(
            LisaDrawerAction.entries.any { it.section == LisaDrawerSection.SYSTEM && it == LisaDrawerAction.SETTINGS },
        )
    }

    @Test
    fun `permission checklist covers every onboarding card`() {
        assertEquals(
            listOf(
                "mic",
                "notifications",
                "camera",
                "phone",
                "contacts",
                "sms",
                "location",
                "gallery",
                "call_handle",
                "bluetooth",
            ),
            LisaPermissionWizard.coreItems.map { it.id },
        )
        val mic = LisaPermissionWizard.coreItems.first()
        assertEquals("Microphone", mic.title)
        assertEquals("Taaki tum Lisa se baat kar sako. Zaroori hai.", mic.description)
        assertTrue(LisaPermissionWizard.coreItems.all { it.permissions.isNotEmpty() && it.glyph.isNotBlank() })
    }

    @Test
    fun `permission status allReady requires every group`() {
        assertTrue(LisaPermissionStatus(true, true, true, true).allReady)
        assertFalse(LisaPermissionStatus(true, true, true, false).allReady)
        assertFalse(LisaPermissionStatus(false, true, true, true).allReady)
    }

    @Test
    fun `yaadein learned tasks cover the reference list`() {
        assertEquals(5, lisaLearnedTasks.size)
        assertEquals(
            listOf("gemini-ask", "chatgpt-ask", "gemini-video", "gemini-image", "chatgpt-image"),
            lisaLearnedTasks.map { it.id },
        )
        assertTrue(lisaLearnedTasks.all { it.meta.isNotBlank() && it.prompt.isNotBlank() })
    }
}
