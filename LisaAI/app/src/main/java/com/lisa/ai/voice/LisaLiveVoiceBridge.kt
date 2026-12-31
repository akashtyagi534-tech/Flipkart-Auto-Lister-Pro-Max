package com.lisa.ai.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.lisa.ai.avatar.LisaLipSyncSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Which audio pipeline is currently producing Lisa's voice. */
enum class LisaVoiceTransportMode(val label: String) {
    GEMINI_LIVE("Live (Gemini)"),
    LOCAL_PROSODY_TTS("Local Voice"),
}

data class LisaLiveVoiceConfig(
    val apiKey: String,
    val model: String = DEFAULT_LIVE_MODEL,
    val personalityPrompt: String = DEFAULT_PERSONALITY_PROMPT,
    val languageCode: String = "hi-IN",
    val voiceName: String = DEFAULT_VOICE_NAME,
    val preferLiveWs: Boolean = true,
) {
    companion object {
        const val DEFAULT_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview"
        const val DEFAULT_PERSONALITY_PROMPT =
            "Tum Lisa ho — warm, natural Hinglish AI companion. Short, clear jawab do."
        const val DEFAULT_VOICE_NAME = "Aoede"
        const val LIVE_ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/" +
                "google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent"
    }
}

sealed interface LisaLiveServerEvent {
    data object SetupComplete : LisaLiveServerEvent
    data class AudioChunk(val pcm: ByteArray, val sampleRate: Int) : LisaLiveServerEvent
    data class TranscriptDelta(val text: String) : LisaLiveServerEvent
    data object Interrupted : LisaLiveServerEvent
    data object TurnComplete : LisaLiveServerEvent
    data class ErrorEvent(val message: String) : LisaLiveServerEvent
}

/**
 * Pure JSON/base64 protocol helpers for the Gemini Live BidiGenerateContent WebSocket.
 * Kept free of Android/Looper dependencies so they can be unit-tested on the JVM.
 */
object LisaLiveProtocol {
    const val DEFAULT_SAMPLE_RATE = 24000
    private val rateRegex = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE)

    fun buildSetupPayload(config: LisaLiveVoiceConfig): String {
        val speechConfig = JSONObject().apply {
            put("languageCode", config.languageCode.ifBlank { "hi-IN" })
            put(
                "voiceConfig",
                JSONObject().put(
                    "prebuiltVoiceConfig",
                    JSONObject().put(
                        "voiceName",
                        config.voiceName.ifBlank { LisaLiveVoiceConfig.DEFAULT_VOICE_NAME },
                    ),
                ),
            )
        }
        val generationConfig = JSONObject().apply {
            put("responseModalities", JSONArray().put("AUDIO"))
            put("speechConfig", speechConfig)
        }
        val model = config.model.trim().removePrefix("models/")
            .ifBlank { LisaLiveVoiceConfig.DEFAULT_LIVE_MODEL }
        val setup = JSONObject().apply {
            put("model", "models/$model")
            put("generationConfig", generationConfig)
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            config.personalityPrompt.ifBlank {
                                LisaLiveVoiceConfig.DEFAULT_PERSONALITY_PROMPT
                            },
                        ),
                    ),
                ),
            )
            // Ask the server for transcripts so chat bubbles can show what was spoken live.
            put("outputAudioTranscription", JSONObject())
            put("inputAudioTranscription", JSONObject())
        }
        return JSONObject().put("setup", setup).toString()
    }

    fun buildClientContentPayload(prompt: String): String {
        val turn = JSONObject()
            .put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        val clientContent = JSONObject()
            .put("turns", JSONArray().put(turn))
            .put("turnComplete", true)
        return JSONObject().put("clientContent", clientContent).toString()
    }

    fun sampleRateFromMime(mimeType: String): Int {
        val match = rateRegex.find(mimeType) ?: return DEFAULT_SAMPLE_RATE
        return match.groupValues[1].toIntOrNull()
            ?.takeIf { it in 8000..48000 }
            ?: DEFAULT_SAMPLE_RATE
    }

    fun parseServerMessage(raw: String): List<LisaLiveServerEvent> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val events = mutableListOf<LisaLiveServerEvent>()
        if (root.has("setupComplete")) {
            events.add(LisaLiveServerEvent.SetupComplete)
        }
        root.optJSONObject("error")?.let { error ->
            val message = error.optString("message", "").trim()
            if (message.isNotEmpty()) {
                events.add(LisaLiveServerEvent.ErrorEvent(message))
            }
        }
        val serverContent = root.optJSONObject("serverContent") ?: return events
        if (serverContent.optBoolean("interrupted", false)) {
            events.add(LisaLiveServerEvent.Interrupted)
        }
        val modelTurn = serverContent.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        val modelTurnText = StringBuilder()
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData")
                val mime = inlineData?.optString("mimeType", "").orEmpty()
                if (mime.startsWith("audio/pcm", ignoreCase = true)) {
                    val data = inlineData?.optString("data", "").orEmpty()
                    val pcm = runCatching { Base64.getMimeDecoder().decode(data) }.getOrNull()
                    if (pcm != null && pcm.isNotEmpty()) {
                        events.add(
                            LisaLiveServerEvent.AudioChunk(
                                pcm = pcm,
                                sampleRate = sampleRateFromMime(mime),
                            ),
                        )
                    }
                } else {
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) modelTurnText.append(text)
                }
            }
        }
        val transcription = serverContent
            .optJSONObject("outputTranscription")
            ?.optString("text", "")
            .orEmpty()
        // Prefer the dedicated transcription channel; fall back to text parts when absent
        // so the same words are never appended twice.
        val transcript = when {
            transcription.isNotEmpty() -> transcription
            modelTurnText.isNotEmpty() -> modelTurnText.toString()
            else -> ""
        }
        if (transcript.isNotEmpty()) {
            events.add(LisaLiveServerEvent.TranscriptDelta(transcript))
        }
        if (serverContent.optBoolean("turnComplete", false)) {
            events.add(LisaLiveServerEvent.TurnComplete)
        }
        return events
    }
}

/**
 * Bridges the Gemini Live full-duplex WebSocket session to Lisa's existing voice pipeline.
 *
 * - Audio PCM chunks from Gemini are streamed through [LisaPcmAudioPlayer] (AudioTrack) on a
 *   dedicated worker thread and drive the same [LisaLipSyncSource] contract as local TTS.
 * - [bargeIn] cuts PCM playback + lip-sync immediately and drops the rest of the interrupted
 *   turn (including late frames that arrive before the server's `turnComplete`).
 * - Any failure (missing BYOK key, no network, socket close, server error) falls back honestly
 *   to [LisaVoiceController]'s [LisaVoiceProsody] + TextToSpeech pipeline; callers are told
 *   through [onFallbackToLocal] so an in-flight prompt can be re-run on the text engine.
 * - The API key only travels in the WebSocket URL and is never logged.
 */
class LisaLiveVoiceBridge(
    context: Context,
    private val onLipSyncUpdate: (LisaLipSyncSource) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onTranscriptDelta: (String, Boolean) -> Unit,
    private val onTransportChanged: (LisaVoiceTransportMode, String?) -> Unit,
    private val onFallbackToLocal: (String, String?) -> Unit,
) {
    @Suppress("unused")
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()
    private val pcmPlayer = LisaPcmAudioPlayer(onTurnDrained = { onMain { finishLiveTurn() } })

    private val _transportMode = MutableStateFlow(LisaVoiceTransportMode.LOCAL_PROSODY_TTS)
    val transportMode: StateFlow<LisaVoiceTransportMode> = _transportMode.asStateFlow()

    private val _liveConnected = MutableStateFlow(false)
    val liveConnected: StateFlow<Boolean> = _liveConnected.asStateFlow()

    private var socket: WebSocket? = null
    private var config: LisaLiveVoiceConfig? = null
    private var released = false

    // Turn bookkeeping (main thread only).
    private var turnActive = false
    private var dropNextTurnComplete = false
    private var turnHadAudio = false
    private var turnSpeaking = false
    private var turnStartNanos = 0L
    private var pendingTurnTranscript = ""
    private var pendingPrompt: String? = null
    private val transcriptBuffer = StringBuilder()

    fun connectGeminiLive(config: LisaLiveVoiceConfig) {
        onMain {
            if (released) return@onMain
            this.config = config
            closeSocketOnly()
            resetTurnState()
            transcriptBuffer.setLength(0)
            pendingPrompt = null
            if (!config.preferLiveWs || config.apiKey.isBlank()) {
                val reason = if (config.apiKey.isBlank()) {
                    "Gemini Live key missing hai — Local Prosody TTS active."
                } else {
                    "Live voice off hai — Local Prosody TTS active."
                }
                switchToLocal(reason, pending = null, announce = false)
                return@onMain
            }
            _liveConnected.value = false
            _transportMode.value = LisaVoiceTransportMode.LOCAL_PROSODY_TTS
            val url = buildString {
                append(LisaLiveVoiceConfig.LIVE_ENDPOINT)
                append("?key=")
                append(URLEncoder.encode(config.apiKey.trim(), "UTF-8"))
            }
            val request = runCatching { Request.Builder().url(url).build() }.getOrNull()
            if (request == null) {
                switchToLocal(
                    "Live URL invalid — Local Prosody TTS active.",
                    pending = null,
                    announce = true,
                )
                return@onMain
            }
            val listener = object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    val cfg = this@LisaLiveVoiceBridge.config
                    if (cfg == null || socket !== ws || released) {
                        runCatching { ws.close(1000, "stale") }
                        return
                    }
                    val sent = runCatching {
                        ws.send(LisaLiveProtocol.buildSetupPayload(cfg))
                    }.getOrDefault(false)
                    if (!sent) {
                        onMain {
                            if (socket === ws) {
                                closeSocketOnly()
                                switchToLocal(
                                    "Live setup send fail hua — Local Prosody TTS active.",
                                    pending = pendingPrompt,
                                    announce = true,
                                )
                            }
                        }
                    }
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    if (socket !== ws) return
                    val events = LisaLiveProtocol.parseServerMessage(text)
                    if (events.isEmpty()) return
                    onMain {
                        if (socket === ws) handleServerEvents(events)
                    }
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    Log.w("LisaLiveVoice", "Gemini Live socket failure: ${t.javaClass.simpleName}")
                    onMain {
                        if (socket === ws) {
                            closeSocketOnly()
                            switchToLocal(
                                "Live voice connect nahi hua — Local Prosody TTS active.",
                                pending = pendingPrompt,
                                announce = true,
                            )
                        }
                    }
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    onMain {
                        if (socket === ws) {
                            socket = null
                            _liveConnected.value = false
                            if (!released) {
                                switchToLocal(
                                    "Live voice session band ho gaya — Local Prosody TTS active.",
                                    pending = pendingPrompt,
                                    announce = true,
                                )
                            }
                        }
                    }
                }
            }
            socket = runCatching { client.newWebSocket(request, listener) }.getOrNull()
            if (socket == null) {
                switchToLocal(
                    "Live voice start nahi hua — Local Prosody TTS active.",
                    pending = null,
                    announce = true,
                )
            }
        }
    }

    /**
     * Sends a user prompt to the active Live session. Returns false when Live is not connected
     * (or the frame could not be sent) so the caller can use the text + local TTS pipeline.
     */
    fun sendUserPromptLive(prompt: String): Boolean {
        val clean = prompt.trim()
        if (clean.isEmpty() || released) return false
        val ws = socket
        val isLive = _transportMode.value == LisaVoiceTransportMode.GEMINI_LIVE &&
            _liveConnected.value && ws != null
        if (!isLive) return false

        // Barge-in: cut any audio still playing from the previous turn.
        bargeIn()
        val sent = runCatching {
            ws!!.send(LisaLiveProtocol.buildClientContentPayload(clean))
        }.getOrDefault(false)
        if (!sent) {
            onMain {
                closeSocketOnly()
                switchToLocal(
                    "Live send fail hua — Local Prosody TTS par switch.",
                    pending = clean,
                    announce = true,
                )
            }
            return false
        }
        turnActive = true
        pendingPrompt = clean
        transcriptBuffer.setLength(0)
        return true
    }

    /** Interrupt / barge-in: immediately cut audio + lip-sync and drop the interrupted turn. */
    fun bargeIn() {
        onMain {
            pcmPlayer.stop()
            transcriptBuffer.setLength(0)
            pendingTurnTranscript = ""
            turnHadAudio = false
            pendingPrompt = null
            if (turnActive) dropNextTurnComplete = true
            signalSpeaking(false)
        }
    }

    /** Explicit user switch back to Local voice (closes the socket, cancels any turn). */
    fun disconnectToLocal(reason: String = "Local voice selected.") {
        onMain {
            closeSocketOnly()
            switchToLocal(reason, pending = null, announce = false)
        }
    }

    fun shutdown() {
        onMain {
            if (released) return@onMain
            released = true
            closeSocketOnly()
            resetTurnState()
            transcriptBuffer.setLength(0)
            pendingPrompt = null
            pcmPlayer.stop()
            pcmPlayer.release()
            runCatching { client.dispatcher.executorService.shutdown() }
            runCatching { client.connectionPool.evictAll() }
        }
    }

    private fun handleServerEvents(events: List<LisaLiveServerEvent>) {
        for (event in events) {
            when (event) {
                is LisaLiveServerEvent.SetupComplete -> {
                    _liveConnected.value = true
                    _transportMode.value = LisaVoiceTransportMode.GEMINI_LIVE
                    onTransportChanged(LisaVoiceTransportMode.GEMINI_LIVE, null)
                }

                is LisaLiveServerEvent.AudioChunk -> {
                    if (dropNextTurnComplete) continue
                    pendingPrompt = null
                    if (!turnHadAudio) {
                        turnHadAudio = true
                        turnStartNanos = System.nanoTime()
                    }
                    if (!turnSpeaking) {
                        turnSpeaking = true
                        onSpeakingChanged(true)
                    }
                    val lipText = transcriptBuffer.toString().trim().ifBlank { "हा" }
                    onLipSyncUpdate(
                        LisaLipSyncSource(
                            text = lipText,
                            isSpeaking = true,
                            startedAtNanos = turnStartNanos,
                            speechRate = 1.0f,
                        ),
                    )
                    pcmPlayer.enqueue(event.pcm, event.sampleRate)
                }

                is LisaLiveServerEvent.TranscriptDelta -> {
                    // Ignore transcript fragments of a turn that was already interrupted.
                    if (dropNextTurnComplete) continue
                    transcriptBuffer.append(event.text)
                    onTranscriptDelta(event.text, false)
                }

                is LisaLiveServerEvent.Interrupted -> {
                    pcmPlayer.stop()
                    transcriptBuffer.setLength(0)
                    turnHadAudio = false
                    signalSpeaking(false)
                }

                is LisaLiveServerEvent.TurnComplete -> {
                    val text = transcriptBuffer.toString().trim()
                    transcriptBuffer.setLength(0)
                    turnActive = false
                    pendingPrompt = null
                    if (dropNextTurnComplete) {
                        dropNextTurnComplete = false
                        turnHadAudio = false
                        signalSpeaking(false)
                        continue
                    }
                    if (turnHadAudio) {
                        pendingTurnTranscript = text
                        pcmPlayer.endOfTurn()
                    } else {
                        finishLiveTurn(text)
                    }
                }

                is LisaLiveServerEvent.ErrorEvent -> {
                    closeSocketOnly()
                    switchToLocal(
                        "Live error: ${event.message} — Local Prosody TTS active.",
                        pending = pendingPrompt,
                        announce = true,
                    )
                    return
                }
            }
        }
    }

    private fun finishLiveTurn(transcriptOverride: String? = null) {
        val text = (transcriptOverride ?: pendingTurnTranscript).trim()
        pendingTurnTranscript = ""
        turnHadAudio = false
        signalSpeaking(false)
        if (text.isNotEmpty()) onTranscriptDelta(text, true)
    }

    private fun signalSpeaking(speaking: Boolean) {
        if (turnSpeaking != speaking) {
            turnSpeaking = speaking
            onSpeakingChanged(speaking)
        }
        if (!speaking) onLipSyncUpdate(LisaLipSyncSource())
    }

    private fun switchToLocal(reason: String, pending: String?, announce: Boolean) {
        pcmPlayer.stop()
        resetTurnState()
        transcriptBuffer.setLength(0)
        pendingPrompt = null
        _liveConnected.value = false
        _transportMode.value = LisaVoiceTransportMode.LOCAL_PROSODY_TTS
        onSpeakingChanged(false)
        onLipSyncUpdate(LisaLipSyncSource())
        onTransportChanged(
            LisaVoiceTransportMode.LOCAL_PROSODY_TTS,
            reason.takeIf { announce },
        )
        onFallbackToLocal(reason, pending)
    }

    private fun resetTurnState() {
        turnActive = false
        dropNextTurnComplete = false
        turnHadAudio = false
        turnSpeaking = false
        turnStartNanos = 0L
        pendingTurnTranscript = ""
    }

    private fun closeSocketOnly() {
        val ws = socket
        socket = null
        _liveConnected.value = false
        runCatching { ws?.close(1000, "reconnect") }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

/** SharedPreferences persisted voice preferences: transport, personality and language. */
class LisaVoiceSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isLivePreferred(): Boolean = prefs.getBoolean(KEY_LIVE_PREF, true)

    fun setLivePreferred(value: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE_PREF, value).apply()
    }

    fun selectedPresetId(): String? = prefs.getString(KEY_PRESET_ID, null)

    fun setSelectedPresetId(id: String) {
        prefs.edit().putString(KEY_PRESET_ID, id).apply()
    }

    fun language(): LisaVoiceLanguage =
        LisaVoiceLanguage.fromCode(prefs.getString(KEY_LANGUAGE, null))

    fun setLanguage(language: LisaVoiceLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    private companion object {
        const val PREFS_NAME = "lisa_voice_settings"
        const val KEY_LIVE_PREF = "live_voice_preferred"
        const val KEY_PRESET_ID = "selected_preset_id"
        const val KEY_LANGUAGE = "voice_language"
    }
}
