package com.lisa.ai.core

sealed interface LisaUiState {
    data object Idle : LisaUiState
    data object Listening : LisaUiState
    data object Thinking : LisaUiState
    data object Speaking : LisaUiState
    data class Error(val message: String) : LisaUiState
}

data class LisaTurnRequest(
    val sessionId: String,
    val message: String,
    val persona: String = "Lisa",
    val language: String = "hi-IN",
    val activeSkillIds: List<String> = emptyList(),
)

data class LisaTurnResponse(
    val reply: String,
    val usedFallback: Boolean = false,
)

interface LisaAiEngine {
    suspend fun sendTurn(request: LisaTurnRequest): Result<LisaTurnResponse>
}
