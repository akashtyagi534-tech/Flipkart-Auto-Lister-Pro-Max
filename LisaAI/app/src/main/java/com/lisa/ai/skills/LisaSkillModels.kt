package com.lisa.ai.skills

data class LisaSkillItem(
    val id: String,
    val name: String,
    val version: String,
    val sha256: String,
    val summary: String = "",
    val promptHint: String = "",
    val enabledByDefault: Boolean = true
)

data class LisaSkillsManifest(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val skills: List<LisaSkillItem> = emptyList()
)
