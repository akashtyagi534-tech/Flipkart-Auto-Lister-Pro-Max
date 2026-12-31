package com.lisa.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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

    private var speechRecognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private var released = false
    private var pendingPreset: LisaVoicePreset? = null

    private val tts: TextToSpeech by lazy {
        TextToSpeech(context.applicationContext) { status ->
            if (!released) {
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts.language = Locale("hi", "IN")
                    pendingPreset?.let { LisaPersonaVoicePresets.applyToTts(tts, it) }
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                            isSpeakingNow = true
                            val startNanos = System.nanoTime()
                            utteranceStartedNanos = startNanos
                            _lipSyncSource.value = LisaLipSyncSource(
                                text = currentUtteranceText,
                                isSpeaking = true,
                                startedAtNanos = startNanos,
                                speechRate = currentSpeechRate,
                            )
                            onEvent(LisaVoiceEvent.SpeakingStarted)
                        }

                        override fun onRangeStart(
                            utteranceId: String?,
                            start: Int,
                            end: Int,
                            frame: Int,
                        ) {
                            val current = _lipSyncSource.value
                            if (!current.isSpeaking) return
                            val base = utteranceStartedNanos.takeIf { it > 0L } ?: System.nanoTime()
                            val atMs = ((System.nanoTime() - base) / 1_000_000L).coerceAtLeast(0L)
                            _lipSyncSource.value = current.copy(
                                rangeStart = start.coerceAtLeast(0),
                                rangeEnd = end.coerceAtLeast(start),
                                hasRange = end > start,
                                rangeAtMs = atMs,
                            )
                        }

                        override fun onDone(utteranceId: String?) {
                            resetLipSync()
                            _isSpeaking.value = false
                            isSpeakingNow = false
                            onEvent(LisaVoiceEvent.SpeakingFinished)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            resetLipSync()
                            _isSpeaking.value = false
                            isSpeakingNow = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            resetLipSync()
                            _isSpeaking.value = false
                            isSpeakingNow = false
                            onEvent(LisaVoiceEvent.Error("TTS playback error"))
                        }
                    })
                }
            }
        }
    }

    init {
        // Materialize the lazy TTS instance so initialization starts before the first reply.
        tts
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

    fun speak(
        text: String,
        languageTag: String = "hi-IN",
        pitchScale: Float = 1f,
        rateScale: Float = 1f,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!ttsReady) {
            onEvent(LisaVoiceEvent.Error("TTS abhi ready nahi hai (text fallback active)."))
            return
        }
        val preset = pendingPreset
        preset?.let { LisaPersonaVoicePresets.applyToTts(tts, it) }
        tts.language = Locale.forLanguageTag(languageTag)
        val basePitch = preset?.pitch ?: 1.05f
        val baseRate = preset?.speechRate ?: 1f
        val finalPitch = (basePitch * pitchScale.coerceIn(0.8f, 1.25f)).coerceIn(0.6f, 1.6f)
        val finalRate = (baseRate * rateScale.coerceIn(0.8f, 1.25f)).coerceIn(0.6f, 1.5f)
        tts.setPitch(finalPitch)
        tts.setSpeechRate(finalRate)
        currentUtteranceText = clean
        currentSpeechRate = finalRate
        val startNanos = System.nanoTime()
        utteranceStartedNanos = startNanos
        _lipSyncSource.value = LisaLipSyncSource(
            text = clean,
            isSpeaking = true,
            startedAtNanos = startNanos,
            speechRate = finalRate,
        )
        val utteranceId = "lisa_${UUID.randomUUID()}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        _isSpeaking.value = true
        isSpeakingNow = true
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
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
        isSpeakingNow = false
        _isSpeaking.value = false
        resetLipSync()
        runCatching { tts.stop() }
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
        val wasSpeaking = _isSpeaking.value || isSpeakingNow || (ttsReady && tts.isSpeaking)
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
        speechRecognizer?.destroy()
        speechRecognizer = null
        ttsReady = false
        tts.shutdown()
    }
}
