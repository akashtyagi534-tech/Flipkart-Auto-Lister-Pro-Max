package com.lisa.ai.voice

import android.content.Context
import java.io.File

interface LisaWakeWordDetector {
    val engineName: String
    fun isReady(context: Context): Boolean
    fun startListening(onWakeDetected: (keyword: String, confidence: Float) -> Unit)
    fun stopListening()
    fun release()

    /** Optional pause hook (e.g. while Lisa is speaking/listening) so wake never self-triggers. */
    fun setPaused(paused: Boolean) = Unit
}

/**
 * Config & readiness contract for local wake-word engines
 * (Sherpa-ONNX / Porcupine / OpenWakeWord) without touching core engines.
 */
object LisaWakeWordEngine {

    data class Config(
        val phrase: String = "Hey Lisa",
        val modelDirName: String = "wake_models/lisa",
        val sensitivity: Float = 0.65f,
    )

    private var activeDetector: LisaWakeWordDetector? = null

    fun hasLocalModelPack(context: Context, config: Config = Config()): Boolean {
        val assetMatch = runCatching {
            context.assets.list(config.modelDirName)?.isNotEmpty() == true
        }.getOrDefault(false)
        if (assetMatch) return true

        val filesDir = File(context.filesDir, config.modelDirName)
        return filesDir.exists() && (filesDir.listFiles()?.isNotEmpty() == true)
    }

    fun attachDetector(
        context: Context,
        detector: LisaWakeWordDetector,
        config: Config = Config(),
        onWakeTrigger: () -> Unit,
    ): Boolean {
        if (!detector.isReady(context)) return false
        release()
        activeDetector = detector
        detector.startListening { _, confidence ->
            if (confidence >= config.sensitivity) {
                onWakeTrigger()
            }
        }
        return true
    }

    fun stop() {
        activeDetector?.stopListening()
    }

    fun setPaused(paused: Boolean) {
        runCatching { activeDetector?.setPaused(paused) }
    }

    fun activeEngineName(): String? = activeDetector?.engineName

    fun release() {
        activeDetector?.release()
        activeDetector = null
    }
}
