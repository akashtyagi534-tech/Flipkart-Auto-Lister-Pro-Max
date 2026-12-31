package com.lisa.ai.market

data class LisaMarketPlugin(
    val id: String,
    val name: String,
    val version: String,
    val category: String = "skill",
    val summary: String = "",
    val skillIds: List<String> = emptyList(),
    val sha256: String = "",
    val verified: Boolean = false
)

data class LisaMarketCatalog(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val plugins: List<LisaMarketPlugin> = emptyList()
)
