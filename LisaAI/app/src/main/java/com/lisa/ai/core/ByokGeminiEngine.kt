package com.lisa.ai.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ByokGeminiEngine(
    private val apiKeyProvider: () -> String?,
    private val model: String = "gemini-2.5-flash",
    private val fallbackEngine: LisaAiEngine? = null,
) : LisaAiEngine {

    override suspend fun sendTurn(request: LisaTurnRequest): Result<LisaTurnResponse> =
        withContext(Dispatchers.IO) {
            val apiKey = try {
                apiKeyProvider()?.trim()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                return@withContext delegateToFallback(request, error)
            }

            if (apiKey.isNullOrEmpty()) {
                return@withContext delegateToFallback(
                    request = request,
                    error = IllegalStateException("Gemini API key is missing"),
                )
            }

            try {
                val reply = requestGemini(apiKey, request)
                Result.success(LisaTurnResponse(reply = reply, usedFallback = false))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                delegateToFallback(request, error)
            }
        }

    private fun requestGemini(apiKey: String, request: LisaTurnRequest): String {
        val resolvedModel = model.trim().ifEmpty { DEFAULT_MODEL }
        val url = URL("$BASE_URL/models/$resolvedModel:generateContent")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            val body = buildRequestBody(request).toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { output ->
                output.write(body)
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                val errorBody = connection.errorStream
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                    .take(MAX_ERROR_BODY_CHARS)
                throw IOException(
                    buildString {
                        append("Gemini request failed with HTTP ")
                        append(statusCode)
                        if (errorBody.isNotBlank()) {
                            append(": ")
                            append(errorBody)
                        }
                    },
                )
            }

            val responseBody = connection.inputStream
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            return extractReply(responseBody)
        } finally {
            connection.disconnect()
        }
    }

    private fun buildRequestBody(request: LisaTurnRequest): JSONObject {
        val systemInstruction = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put("text", buildSystemInstruction(request)),
            ),
        )
        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", request.message)),
                ),
        )
        return JSONObject()
            .put("systemInstruction", systemInstruction)
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.7))
    }

    private fun extractReply(responseBody: String): String {
        val candidates = JSONObject(responseBody).optJSONArray("candidates")
            ?: throw IOException("Gemini returned no candidates")
        val firstCandidate = candidates.optJSONObject(0)
            ?: throw IOException("Gemini returned no candidates")
        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IOException("Gemini returned an empty reply")

        val reply = buildString {
            for (index in 0 until parts.length()) {
                val part = parts.optJSONObject(index) ?: continue
                if (part.optBoolean("thought", false)) continue
                append(part.optString("text", ""))
            }
        }.trim()

        if (reply.isEmpty()) {
            throw IOException("Gemini returned an empty reply")
        }
        return reply
    }

    private suspend fun delegateToFallback(
        request: LisaTurnRequest,
        error: Exception,
    ): Result<LisaTurnResponse> {
        val fallback = fallbackEngine ?: return Result.failure(error)
        val fallbackResult = try {
            fallback.sendTurn(request)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (fallbackError: Exception) {
            return Result.failure(fallbackError)
        }
        return fallbackResult.map { response -> response.copy(usedFallback = true) }
    }

    private companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        const val CONNECT_TIMEOUT_MS = 30_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_ERROR_BODY_CHARS = 500
    }
}

internal fun buildSystemInstruction(request: LisaTurnRequest): String = buildString {
    val persona = request.persona.trim().ifEmpty { "Lisa" }
    val language = request.language.trim().ifEmpty { "hi-IN" }
    val skills = request.activeSkillIds
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    append("You are ")
    append(persona)
    append(", a helpful AI assistant. ")
    append("Always reply in the language identified by this BCP-47 tag: ")
    append(language)
    append(". ")
    if (skills.isEmpty()) {
        append("No special skills are active for this turn. ")
    } else {
        append("Active skills: ")
        append(skills.joinToString(separator = ", "))
        append(". Use these skills when they are relevant. ")
    }
    append("Be clear, accurate, and concise.")
}
