package com.lisa.ai.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline wake-word detector backed by Vosk (model: vosk-model-small-en-us-0.15).
 *
 * Runs its own 16 kHz mono AudioRecord loop on a dedicated daemon thread and feeds PCM
 * frames to Vosk's [Recognizer]. Triggers on "Hey Lisa" / "Lisa" according to
 * [LisaWakeSensitivity] and the debounce gate in [LisaWakeTriggerGate].
 *
 * Safety:
 * - Never crashes when the model is missing/corrupt, mic permission is absent, or the
 *   native library fails: logs a warning and stops quietly (service keeps running with
 *   tap-to-talk fallback).
 * - Pauses capture while Lisa is listening/speaking (barge-in safety: Lisa's own voice
 *   must not re-trigger wake, and lip-sync/mouth stays owned by the voice controller).
 */
class LisaVoskWakeDetector(
    private val appContext: Context,
    private val settingsProvider: () -> LisaWakeSettings = {
        LisaWakeSettingsStore.load(appContext)
    },
    private val pauseProvider: () -> Boolean = {
        LisaWakeForegroundService.isVoiceBusy()
    },
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : LisaWakeWordDetector {

    override val engineName: String = "Vosk en-us small (offline)"

    private val running = AtomicBoolean(false)
    private val externallyPaused = AtomicBoolean(false)

    @Volatile
    private var worker: Thread? = null

    @Volatile
    private var onWake: ((String, Float) -> Unit)? = null

    override fun isReady(context: Context): Boolean =
        LisaVoskWakeSetup.isModelReady(context)

    override fun startListening(onWakeDetected: (keyword: String, confidence: Float) -> Unit) {
        if (running.get()) return
        if (!LisaVoskWakeSetup.isModelReady(appContext)) {
            Log.w(TAG, "Vosk model not extracted yet — wake detector not started.")
            return
        }
        val hasMic = runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!hasMic) {
            Log.w(TAG, "RECORD_AUDIO permission missing — wake detector not started.")
            return
        }
        onWake = onWakeDetected
        running.set(true)
        val thread = Thread({ runLoop() }, "LisaVoskWake").apply {
            isDaemon = true
            start()
        }
        worker = thread
    }

    override fun setPaused(paused: Boolean) {
        externallyPaused.set(paused)
    }

    override fun stopListening() {
        running.set(false)
        worker?.interrupt()
    }

    override fun release() {
        running.set(false)
        onWake = null
        worker?.interrupt()
        worker = null
    }

    @SuppressLint("MissingPermission")
    private fun runLoop() {
        var model: Model? = null
        var recognizer: Recognizer? = null
        var audioRecord: AudioRecord? = null
        val gate = LisaWakeTriggerGate(settingsProvider())

        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            val modelPath = LisaVoskWakeSetup.resolveModelDir(appContext).absolutePath
            model = Model(modelPath)
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) {
                Log.w(TAG, "AudioRecord min buffer invalid ($minBuffer) — wake detector stopped.")
                return
            }
            val bufferSize = maxOf(minBuffer, SAMPLE_RATE / 5 * BYTES_PER_SAMPLE)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
            audioRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord init failed — wake detector stopped.")
                return
            }

            val buffer = ByteArray(SAMPLE_RATE / 5 * BYTES_PER_SAMPLE) // 200 ms of PCM16
            var recording = false

            while (running.get()) {
                val paused = externallyPaused.get() || pauseProvider()
                if (paused) {
                    if (recording) {
                        runCatching { record.stop() }
                        recording = false
                        runCatching { recognizer.reset() }
                    }
                    runCatching { Thread.sleep(PAUSE_POLL_MS) }
                    continue
                }
                if (!recording) {
                    runCatching { record.startRecording() }
                    recording = true
                    runCatching { recognizer.reset() }
                }

                val read = runCatching { record.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                if (read <= 0) {
                    runCatching { Thread.sleep(20L) }
                    continue
                }

                val isFinal = runCatching { recognizer.acceptWaveForm(buffer, read) }
                    .getOrDefault(false)
                val rawJson = if (isFinal) {
                    runCatching { recognizer.result }.getOrDefault("")
                } else {
                    runCatching { recognizer.partialResult }.getOrDefault("")
                }
                val text = parseTranscript(rawJson, if (isFinal) "text" else "partial")
                if (text.isBlank()) continue

                gate.updateSettings(settingsProvider())
                val decision = gate.evaluate(text, isFinal, clock()) ?: continue
                Log.i(TAG, "Wake phrase detected (${decision.keyword}, conf=${decision.confidence}).")
                runCatching { onWake?.invoke(decision.keyword, decision.confidence) }
                runCatching { recognizer.reset() }
                runCatching { Thread.sleep(POST_TRIGGER_SETTLE_MS) }
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (err: Throwable) {
            if (running.get()) {
                Log.w(TAG, "Vosk wake loop stopped: ${err.javaClass.simpleName}")
            }
        } finally {
            running.set(false)
            runCatching { audioRecord?.stop() }
            runCatching { audioRecord?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    companion object {
        private const val TAG = "LisaVoskWake"
        const val SAMPLE_RATE = 16000
        private const val BYTES_PER_SAMPLE = 2
        private const val PAUSE_POLL_MS = 80L
        private const val POST_TRIGGER_SETTLE_MS = 150L

        /**
         * Extracts the transcript text from a Vosk result/partial JSON string.
         * Vosk returns `{"text":"hey lisa"}` for final results and `{"partial":"hey lisa"}`
         * for partials; unknown/malformed input returns an empty string.
         */
        fun parseTranscript(rawJson: String?, key: String): String {
            if (rawJson.isNullOrBlank()) return ""
            return runCatching {
                JSONObject(rawJson).optString(key, "").trim()
            }.getOrDefault("")
        }
    }
}
