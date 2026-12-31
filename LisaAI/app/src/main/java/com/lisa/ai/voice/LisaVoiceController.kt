package com.lisa.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaLipSyncSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

sealed interface LisaVoiceEvent {
    data object ListeningStarted : LisaVoiceEvent
    data class PartialTranscript(val text: String) : LisaVoiceEvent
    data class FinalTranscript(val text: String) : LisaVoiceEvent
    data object SpeakingStarted : LisaVoiceEvent
    data object SpeakingFinished : LisaVoiceEvent
    data object Interrupted : LisaVoiceEvent
    data class Error(val message: String) : LisaVoiceEvent
}

class LisaVoiceController(
    private val context: Context,
    private val onEvent: (LisaVoiceEvent) -> Unit
) {
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _lipSyncSource = MutableStateFlow(LisaLipSyncSource())
    val lipSyncSource: StateFlow<LisaLipSyncSource> = _lipSyncSource.asStateFlow()

    /** Emotion-aware voice profile of the reply currently being spoken (null when silent). */
    private val _activeVoiceStyle = MutableStateFlow<LisaVoiceStyle?>(null)
    val activeVoiceStyle: StateFlow<LisaVoiceStyle?> = _activeVoiceStyle.asStateFlow()

    @Volatile
    private var currentUtteranceText: String = ""

    @Volatile
    private var currentSpeechRate: Float = 1f

    @Volatile
    private var utteranceStartedNanos: Long = 0L

    @Volatile
    var isSpeakingNow: Boolean = false
        private set

    @Volatile
    private var onUserInterrupt: (() -> Unit)? = null

    @Volatile
    private var onWakePhrase: (() -> Unit)? = null

    /** Barge-in hook into the live WebSocket/PCM transport (set by the host activity). */
    @Volatile
    private var liveBargeInHandler: (() -> Unit)? = null

    /** True while Gemini Live PCM audio is driving speaking + lip-sync. */
    @Volatile
    private var liveSpeakingActive: Boolean = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private var released = false
    private var pendingPreset: LisaVoicePreset? = null

    // Chunked utterance state (sentence/clause streaming for lower first-word latency).
    @Volatile
    private var activePlan: LisaUtterancePlan? = null

    @Volatile
    private var activeChunkIndex: Int = 0

    @Volatile
    private var activeUtteranceId: String? = null

    @Volatile
    private var activePitch: Float = 1.05f

    @Volatile
    private var activeRate: Float = 1f

    @Volatile
    private var announcedSpeaking: Boolean = false

    private var appliedVoiceTag: String? = null

    private val tts: TextToSpeech by lazy {
        TextToSpeech(context.applicationContext) { status ->
            if (!released) {
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    applyVoiceForLanguage("hi-IN")
                    pendingPreset?.let { LisaPersonaVoicePresets.applyToTts(tts, it) }
                    attachProgressListener()
                }
            }
        }
    }

    init {
        // Materialize the lazy TTS instance so initialization starts before the first reply.
        tts
    }

    private fun attachProgressListener() {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                _isSpeaking.value = true
                isSpeakingNow = true
                val startNanos = System.nanoTime()
                utteranceStartedNanos = startNanos
                val current = _lipSyncSource.value
                _lipSyncSource.value = if (current.isSpeaking) {
                    current.copy(
                        startedAtNanos = startNanos,
                        rangeStart = 0,
                        rangeEnd = 0,
                        hasRange = false,
                        rangeAtMs = 0L,
                    )
                } else {
                    LisaLipSyncSource(
                        text = currentUtteranceText,
                        isSpeaking = true,
                        startedAtNanos = startNanos,
                        speechRate = currentSpeechRate,
                    )
                }
                if (!announcedSpeaking) {
                    announcedSpeaking = true
                    onEvent(LisaVoiceEvent.SpeakingStarted)
                }
            }

            override fun onRangeStart(
                utteranceId: String?,
                start: Int,
                end: Int,
                frame: Int,
            ) {
                if (utteranceId != activeUtteranceId) return
                val current = _lipSyncSource.value
                if (!current.isSpeaking) return
                val base = utteranceStartedNanos.takeIf { it > 0L } ?: System.nanoTime()
                val atMs = ((System.nanoTime() - base) / 1_000_000L).coerceAtLeast(0L)
                val textLen = current.text.length
                val safeStart = start.coerceIn(0, textLen)
                val safeEnd = end.coerceIn(safeStart, textLen)
                _lipSyncSource.value = current.copy(
                    rangeStart = safeStart,
                    rangeEnd = safeEnd,
                    hasRange = safeEnd > safeStart,
                    rangeAtMs = atMs,
                )
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                advanceChunkOrFinish()
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId != activeUtteranceId) return
                finishSpeaking()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                failSpeaking()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId != activeUtteranceId) return
                failSpeaking()
            }
        })
    }

    /**
     * Selects the best available Indian voice (hi-IN preferred, female cues, offline first)
     * and falls back gracefully to requested -> hi-IN -> en-IN when voices / language packs
     * are missing. Never throws; a TTS that only supports its default voice keeps working.
     */
    private fun applyVoiceForLanguage(languageTag: String) {
        if (appliedVoiceTag == languageTag) return
        val engine = tts
        val requested = runCatching { Locale.forLanguageTag(languageTag) }
            .getOrDefault(Locale("hi", "IN"))
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        if (voices.isNotEmpty()) {
            val candidates = voices.map { voice ->
                LisaVoiceCandidate(
                    name = voice.name.orEmpty(),
                    localeTag = voice.locale?.toLanguageTag().orEmpty(),
                    isNetworkRequired = voice.isNetworkConnectionRequired,
                    quality = voice.quality,
                )
            }
            val best = LisaProsodyEngine.selectBestVoice(candidates, requested.language)
            val chosen = best?.let { pick -> voices.firstOrNull { it.name == pick.name } }
            if (chosen != null) {
                runCatching {
                    engine.voice = chosen
                    engine.language = chosen.locale
                }
                appliedVoiceTag = languageTag
                return
            }
        }
        val fallbacks = listOf(requested, Locale("hi", "IN"), Locale("en", "IN"))
        val usable = fallbacks.firstOrNull { locale ->
            runCatching {
                engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE
            }.getOrDefault(false)
        }
        if (usable != null) {
            runCatching { engine.language = usable }
            appliedVoiceTag = languageTag
        }
    }

    /**
     * Connects barge-in to the [LisaLiveVoiceBridge] so mic press / wake word / interrupt
     * immediately silences live PCM playback as well as local TTS.
     */
    fun attachLiveBargeIn(handler: (() -> Unit)?) {
        liveBargeInHandler = handler
    }

    /**
     * Called by [LisaLiveVoiceBridge] on the main thread when Live audio playback starts or
     * drains. Mirrors the local TTS speaking + lip-sync contract so avatar motion, stage bar
     * and barge-in behave identically on both transports. Local TTS always wins if active.
     */
    fun onLiveSpeaking(speaking: Boolean) {
        if (released || activePlan != null) return
        if (speaking) {
            if (liveSpeakingActive) return
            liveSpeakingActive = true
            _isSpeaking.value = true
            isSpeakingNow = true
            onEvent(LisaVoiceEvent.SpeakingStarted)
        } else {
            if (!liveSpeakingActive) return
            liveSpeakingActive = false
            _isSpeaking.value = false
            isSpeakingNow = false
            resetLipSync()
            onEvent(LisaVoiceEvent.SpeakingFinished)
        }
    }

    /** Called by [LisaLiveVoiceBridge] for every Live PCM chunk (main thread). */
    fun onLiveLipSync(source: LisaLipSyncSource) {
        if (released || activePlan != null) return
        _lipSyncSource.value = source
    }

    fun startListening(languageTag: String = "hi-IN") {
        // Barge-in: agar Lisa bol rahi hai to pehle chup karao
        bargeIn()

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onEvent(LisaVoiceEvent.Error("Speech recognizer available nahi hai."))
            return
        }

        val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            speechRecognizer = it
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _isListening.value = true
                onEvent(LisaVoiceEvent.ListeningStarted)
            }

            override fun onBeginningOfSpeech() {
                bargeIn()
            }

            override fun onRmsChanged(rmsdB: Float) {
                handleUserSpeechDetected(rmsdB)
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                _isListening.value = false
            }

            override fun onError(error: Int) {
                _isListening.value = false
                onEvent(LisaVoiceEvent.Error("STT error code: $error"))
            }

            override fun onResults(results: Bundle?) {
                _isListening.value = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                    .trim()
                if (text.isNotEmpty()) {
                    onEvent(LisaVoiceEvent.FinalTranscript(text))
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                    .trim()
                if (text.isNotEmpty()) {
                    onEvent(LisaVoiceEvent.PartialTranscript(text))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer.startListening(intent)
    }

    fun stopListening() {
        _isListening.value = false
        speechRecognizer?.stopListening()
    }

    fun applyPreset(preset: LisaVoicePreset) {
        pendingPreset = preset
        if (ttsReady && !released) {
            LisaPersonaVoicePresets.applyToTts(tts, preset)
        }
    }

    /**
     * Speaks a reply with Hinglish prosody: markdown/emoji cleanup, sentence/clause chunking,
     * an emotion-aware [LisaVoiceStyle] profile (when [emotion] is provided) and the same
     * real-TTS lip-sync contract as before (onStart / onRangeStart / onDone / onStop / onError).
     */
    fun speak(
        text: String,
        languageTag: String = "hi-IN",
        pitchScale: Float = 1f,
        rateScale: Float = 1f,
        emotion: LisaAvatarEmotionState? = null,
        preferredStyle: LisaVoiceStyle? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (liveSpeakingActive) {
            // Never overlap local TTS with Gemini Live PCM playback.
            liveSpeakingActive = false
            liveBargeInHandler?.invoke()
        }
        if (!ttsReady) {
            onEvent(LisaVoiceEvent.Error("TTS abhi ready nahi hai (text fallback active)."))
            return
        }
        val preset = pendingPreset
        preset?.let { LisaPersonaVoicePresets.applyToTts(tts, it) }
        runCatching { applyVoiceForLanguage(languageTag) }
        val plan = LisaProsodyEngine.buildPlan(
            rawReply = clean,
            emotion = emotion ?: LisaAvatarEmotionState(),
            preferredStyle = preferredStyle,
        )
        if (plan.chunks.isEmpty()) return
        val presetPitch = preset?.pitch ?: 1.05f
        val presetRate = preset?.speechRate ?: 1f
        activePitch = LisaProsodyEngine.mixPitch(presetPitch, plan.pitch, pitchScale)
        activeRate = LisaProsodyEngine.mixRate(presetRate, plan.speechRate, rateScale)
        activePlan = plan
        activeChunkIndex = 0
        activeUtteranceId = null
        announcedSpeaking = false
        _activeVoiceStyle.value = plan.style
        _isSpeaking.value = true
        isSpeakingNow = true
        speakCurrentChunk()
    }

    private fun speakCurrentChunk() {
        val plan = activePlan
        if (!ttsReady || released || plan == null) {
            finishSpeaking(emitEvent = false)
            return
        }
        val chunk = plan.chunks.getOrNull(activeChunkIndex)
        if (chunk.isNullOrBlank()) {
            advanceChunkOrFinish()
            return
        }
        val spokenText = if (activeChunkIndex == 0 && plan.leadCue != null) {
            plan.leadCue + chunk
        } else {
            chunk
        }
        val engine = tts
        val utteranceId = "lisa_${UUID.randomUUID()}"
        activeUtteranceId = utteranceId
        runCatching {
            engine.setPitch(activePitch)
            engine.setSpeechRate(activeRate)
        }
        currentUtteranceText = spokenText
        currentSpeechRate = activeRate
        val startNanos = System.nanoTime()
        utteranceStartedNanos = startNanos
        _lipSyncSource.value = LisaLipSyncSource(
            text = spokenText,
            isSpeaking = true,
            startedAtNanos = startNanos,
            speechRate = activeRate,
        )
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val status = engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (status == TextToSpeech.ERROR) {
            failSpeaking()
        }
    }

    private fun advanceChunkOrFinish() {
        val plan = activePlan
        val nextIndex = activeChunkIndex + 1
        if (plan != null && nextIndex < plan.chunks.size) {
            activeChunkIndex = nextIndex
            speakCurrentChunk()
        } else {
            finishSpeaking()
        }
    }

    private fun clearUtteranceState() {
        activePlan = null
        activeChunkIndex = 0
        activeUtteranceId = null
        announcedSpeaking = false
        _activeVoiceStyle.value = null
    }

    private fun finishSpeaking(emitEvent: Boolean = true) {
        clearUtteranceState()
        resetLipSync()
        _isSpeaking.value = false
        isSpeakingNow = false
        if (emitEvent) onEvent(LisaVoiceEvent.SpeakingFinished)
    }

    private fun failSpeaking() {
        clearUtteranceState()
        resetLipSync()
        _isSpeaking.value = false
        isSpeakingNow = false
        onEvent(LisaVoiceEvent.Error("TTS playback error"))
    }

    private fun resetLipSync() {
        currentUtteranceText = ""
        utteranceStartedNanos = 0L
        _lipSyncSource.value = LisaLipSyncSource()
    }

    fun bindCallbacks(
        onInterrupt: () -> Unit,
        onWakeWord: () -> Unit,
    ) {
        onUserInterrupt = onInterrupt
        onWakePhrase = onWakeWord
    }

    fun stopSpeakingImmediately() {
        liveSpeakingActive = false
        runCatching { liveBargeInHandler?.invoke() }
        clearUtteranceState()
        isSpeakingNow = false
        _isSpeaking.value = false
        resetLipSync()
        if (ttsReady && !released) {
            runCatching { tts.stop() }
        }
    }

    fun handleUserSpeechDetected(rmsDb: Float) {
        if (isSpeakingNow && rmsDb > 2.5f) {
            stopSpeakingImmediately()
            onUserInterrupt?.invoke()
        }
    }

    fun triggerWakeWordDetected() {
        stopSpeakingImmediately()
        onWakePhrase?.invoke()
    }

    fun stopSpeaking() {
        stopSpeakingImmediately()
    }

    fun bargeIn() {
        val wasSpeaking = _isSpeaking.value || isSpeakingNow || liveSpeakingActive ||
            (ttsReady && !released && tts.isSpeaking)
        stopSpeakingImmediately()
        if (wasSpeaking) {
            onEvent(LisaVoiceEvent.Interrupted)
        }
    }

    fun release() {
        released = true
        stopListening()
        stopSpeaking()
        onUserInterrupt = null
        onWakePhrase = null
        liveBargeInHandler = null
        liveSpeakingActive = false
        speechRecognizer?.destroy()
        speechRecognizer = null
        ttsReady = false
        tts.shutdown()
    }
}
