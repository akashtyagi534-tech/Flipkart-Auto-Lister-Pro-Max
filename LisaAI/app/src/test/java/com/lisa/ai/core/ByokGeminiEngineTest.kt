package com.lisa.ai.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ByokGeminiEngineTest {

    private val request = LisaTurnRequest(
        sessionId = "session-1",
        message = "Namaste",
        activeSkillIds = listOf("small-talk", "translation"),
    )

    @Test
    fun missingKey_delegatesToFallbackAndMarksUsedFallback() = runBlocking {
        val fallback = object : LisaAiEngine {
            override suspend fun sendTurn(request: LisaTurnRequest): Result<LisaTurnResponse> =
                Result.success(LisaTurnResponse(reply = "Fallback reply"))
        }
        val engine = ByokGeminiEngine(
            apiKeyProvider = { null },
            fallbackEngine = fallback,
        )

        val response = engine.sendTurn(request).getOrThrow()

        assertEquals("Fallback reply", response.reply)
        assertTrue(response.usedFallback)
    }

    @Test
    fun blankKey_withoutFallback_returnsFailure() = runBlocking {
        val engine = ByokGeminiEngine(apiKeyProvider = { "   " })

        val result = engine.sendTurn(request)

        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
    }

    @Test
    fun fallback_receivesOriginalRequest() = runBlocking {
        var received: LisaTurnRequest? = null
        val fallback = object : LisaAiEngine {
            override suspend fun sendTurn(request: LisaTurnRequest): Result<LisaTurnResponse> {
                received = request
                return Result.success(LisaTurnResponse(reply = "ok"))
            }
        }
        val engine = ByokGeminiEngine(
            apiKeyProvider = { "" },
            fallbackEngine = fallback,
        )

        engine.sendTurn(request)

        assertEquals(request, received)
    }

    @Test
    fun failedFallback_returnsFailure() = runBlocking {
        val fallback = object : LisaAiEngine {
            override suspend fun sendTurn(request: LisaTurnRequest): Result<LisaTurnResponse> =
                Result.failure(IllegalStateException("fallback failed"))
        }
        val engine = ByokGeminiEngine(
            apiKeyProvider = { null },
            fallbackEngine = fallback,
        )

        val result = engine.sendTurn(request)

        assertTrue(result.isFailure)
        assertEquals("fallback failed", result.exceptionOrNull()?.message)
    }

    @Test
    fun requestDefaults_matchLisaContract() {
        val defaults = LisaTurnRequest(sessionId = "s", message = "hello")

        assertEquals("Lisa", defaults.persona)
        assertEquals("hi-IN", defaults.language)
        assertTrue(defaults.activeSkillIds.isEmpty())
        assertFalse(LisaTurnResponse(reply = "hi").usedFallback)
    }

    @Test
    fun systemInstruction_includesPersona_language_andSkills() {
        val instruction = buildSystemInstruction(request)

        assertTrue(instruction.contains("Lisa"))
        assertTrue(instruction.contains("hi-IN"))
        assertTrue(instruction.contains("small-talk"))
        assertTrue(instruction.contains("translation"))
    }
}
