package com.lisa.ai.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaMarketplaceGuardTest {

    @Test
    fun canInstall_blocksMissingDependencies() {
        val target = LisaSkillPackageMeta(
            id = "pack-voice-pro",
            version = "1.2.0",
            dependencies = listOf("core-audio", "hinglish-companion"),
        )

        val blocked = LisaMarketplaceGuard.canInstall(
            target = target,
            installedIds = setOf("core-audio"),
        )

        assertTrue(blocked is LisaMarketplaceCheck.Blocked)
        assertTrue((blocked as LisaMarketplaceCheck.Blocked).reason.contains("hinglish-companion"))

        val allowed = LisaMarketplaceGuard.canInstall(
            target = target,
            installedIds = setOf("core-audio", "hinglish-companion"),
        )
        assertEquals(LisaMarketplaceCheck.Allowed, allowed)
    }

    @Test
    fun canUninstall_blocksWhenRequiredByInstalledSkill() {
        val installed = listOf(
            LisaSkillPackageMeta(id = "core-audio", version = "1.0.0"),
            LisaSkillPackageMeta(
                id = "pack-voice-pro",
                version = "1.2.0",
                dependencies = listOf("core-audio"),
            ),
        )

        val blocked = LisaMarketplaceGuard.canUninstall(
            targetId = "core-audio",
            installedPackages = installed,
        )

        assertTrue(blocked is LisaMarketplaceCheck.Blocked)
        assertTrue((blocked as LisaMarketplaceCheck.Blocked).reason.contains("pack-voice-pro"))

        val allowed = LisaMarketplaceGuard.canUninstall(
            targetId = "pack-voice-pro",
            installedPackages = installed,
        )
        assertEquals(LisaMarketplaceCheck.Allowed, allowed)
    }

    @Test
    fun pickRollbackVersion_returnsPreviousVersion() {
        val history = listOf("1.0.0", "1.1.0", "1.2.0")

        assertEquals(
            "1.1.0",
            LisaMarketplaceGuard.pickRollbackVersion(history = history, currentVersion = "1.2.0"),
        )
        assertEquals(
            "1.0.0",
            LisaMarketplaceGuard.pickRollbackVersion(history = history, currentVersion = "1.1.0"),
        )
    }
}
