package com.lisa.ai.market

data class LisaSkillPackageMeta(
    val id: String,
    val version: String,
    val dependencies: List<String> = emptyList(),
)

sealed interface LisaMarketplaceCheck {
    data object Allowed : LisaMarketplaceCheck
    data class Blocked(val reason: String) : LisaMarketplaceCheck
}

object LisaMarketplaceGuard {

    fun canInstall(
        target: LisaSkillPackageMeta,
        installedIds: Set<String>,
        supportedEngineVersion: Int = 1,
        requiredEngineVersion: Int = 1,
    ): LisaMarketplaceCheck {
        if (requiredEngineVersion > supportedEngineVersion) {
            return LisaMarketplaceCheck.Blocked(
                "Engine update needed (v$requiredEngineVersion > v$supportedEngineVersion).",
            )
        }
        val missingDeps = target.dependencies.filterNot { it in installedIds }
        if (missingDeps.isNotEmpty()) {
            return LisaMarketplaceCheck.Blocked(
                "Missing dependencies: ${missingDeps.joinToString(", ")}",
            )
        }
        return LisaMarketplaceCheck.Allowed
    }

    fun canUninstall(
        targetId: String,
        installedPackages: List<LisaSkillPackageMeta>,
    ): LisaMarketplaceCheck {
        val dependents = installedPackages
            .filter { it.id != targetId && targetId in it.dependencies }
            .map { it.id }
        if (dependents.isNotEmpty()) {
            return LisaMarketplaceCheck.Blocked(
                "Required by: ${dependents.joinToString(", ")}",
            )
        }
        return LisaMarketplaceCheck.Allowed
    }

    fun pickRollbackVersion(
        history: List<String>,
        currentVersion: String,
    ): String? {
        val idx = history.indexOf(currentVersion)
        if (idx > 0) return history[idx - 1]
        return history.lastOrNull { it != currentVersion }
    }
}
