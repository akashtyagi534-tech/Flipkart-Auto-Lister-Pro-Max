package com.lisa.ai.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.lisa.ai.ui.LisaEdgeGlowOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class LisaWakeForegroundService : Service() {
    private var edgeGlow: LisaEdgeGlowOverlay? = null
    private var alwaysOnActive = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voskSetupInFlight = AtomicBoolean(false)
    private var voskDetectorAttached = false
    private var voskSetupFailed = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ensureEdgeGlow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP,
            LisaAlwaysOnWakeController.ACTION_STOP_ALWAYS_ON -> {
                alwaysOnActive = false
                stopWakeService()
                START_NOT_STICKY
            }

            LisaAlwaysOnWakeController.ACTION_START_ALWAYS_ON -> {
                if (!ensureForegroundNotification()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                alwaysOnActive = true
                // Visual confirmation only — actual wake detection now comes from Vosk.
                showWakePulse(1200L)
                prepareWakeDetector()
                START_STICKY
            }

            ACTION_WAKE_GLOW -> {
                showWakePulse(3200L)
                START_STICKY
            }

            else -> {
                if (!ensureForegroundNotification()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                prepareWakeDetector()
                START_STICKY
            }
        }
    }

    fun onOfflineWakeWordDetected() {
        showWakePulse(3200L)
        onWakeCallback?.invoke()
    }

    override fun onDestroy() {
        alwaysOnActive = false
        voskDetectorAttached = false
        voskSetupInFlight.set(false)
        serviceScope.cancel()
        LisaWakeWordEngine.release()
        edgeGlow?.hideImmediate()
        edgeGlow = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForegroundNotification(): Boolean {
        return try {
            startForeground(NOTIFICATION_ID, buildNotification())
            true
        } catch (err: Exception) {
            Log.w(TAG, "Foreground start fallback: ${err.javaClass.simpleName}")
            false
        }
    }

    /**
     * Attaches a registered detector when the host supplied one; otherwise uses the
     * bundled offline Vosk detector. The bundled zip is extracted on IO on first start;
     * missing/corrupt assets fail gracefully and leave tap-to-talk usable.
     */
    private fun prepareWakeDetector() {
        registeredDetector?.let { detector ->
            if (attachExternalDetector(detector)) return
        }

        // Repeated start commands (e.g. onResume sync) must not restart the mic loop and
        // race two AudioRecord instances; only attach once per service lifetime.
        if (voskDetectorAttached && LisaWakeWordEngine.activeEngineName() == VOSK_ENGINE_NAME) {
            return
        }

        if (LisaVoskWakeSetup.isModelReady(applicationContext)) {
            voskSetupFailed = false
            attachVoskDetector()
            return
        }

        if (!voskSetupInFlight.compareAndSet(false, true)) return
        serviceScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    LisaVoskWakeSetup.installBundledModelFromAssets(applicationContext)
                }
                lastVoskStatus = result.status
                if (result.ok) {
                    voskSetupFailed = false
                    attachVoskDetector()
                } else {
                    voskSetupFailed = true
                    Log.w(TAG, "Vosk setup failed: ${result.status}")
                }
                refreshNotification()
            } catch (err: Throwable) {
                voskSetupFailed = true
                lastVoskStatus = "Vosk setup error: ${err.javaClass.simpleName}"
                Log.w(TAG, "Vosk setup error: ${err.javaClass.simpleName}")
                refreshNotification()
            } finally {
                voskSetupInFlight.set(false)
            }
        }
    }

    private fun attachExternalDetector(detector: LisaWakeWordDetector): Boolean {
        val attached = LisaWakeWordEngine.attachDetector(
            context = applicationContext,
            detector = detector,
        ) {
            onOfflineWakeWordDetected()
        }
        if (!attached) {
            Log.w(TAG, "Registered wake detector not ready.")
        }
        return attached
    }

    private fun attachVoskDetector() {
        val detector = LisaVoskWakeDetector(applicationContext)
        // Sensitivity + cooldown gating live inside the detector's LisaWakeTriggerGate.
        val attached = LisaWakeWordEngine.attachDetector(
            context = applicationContext,
            detector = detector,
            config = LisaWakeWordEngine.Config(sensitivity = 0f),
        ) {
            onOfflineWakeWordDetected()
        }
        voskDetectorAttached = attached
        if (attached) {
            if (lastVoskStatus.isBlank()) lastVoskStatus = "Vosk ready"
            Log.i(TAG, "Offline Vosk wake detector attached.")
        } else {
            Log.w(TAG, "Vosk detector attach failed (model not ready).")
            lastVoskStatus = "Wake model unavailable — tap mic se baat karo."
            voskSetupFailed = true
        }
    }

    private fun refreshNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun stopWakeService() {
        LisaWakeWordEngine.stop()
        edgeGlow?.hideImmediate()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun showWakePulse(durationMs: Long) {
        ensureEdgeGlow()?.showWakePulse(durationMs)
    }

    private fun ensureEdgeGlow(): LisaEdgeGlowOverlay? {
        if (edgeGlow == null &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
        ) {
            edgeGlow = LisaEdgeGlowOverlay(this)
        }
        return edgeGlow
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lisa Wake Guard",
                NotificationManager.IMPORTANCE_LOW,
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val wakePackReport = LisaWakePackValidator.inspect(applicationContext)
        val sensitivity = LisaWakeSettingsStore.load(applicationContext).sensitivity
        val packStatus = when {
            LisaVoskWakeSetup.isModelReady(applicationContext) ->
                "Hey Lisa Ready (Vosk offline • ${sensitivity.label})"
            voskSetupFailed ->
                "Wake model issue — tap mic se baat karo ($lastVoskStatus)"
            wakePackReport.ready ->
                "Vosk model extract ho raha hai…"
            else ->
                "Wake model missing — tap mic se baat karo"
        }
        val contentText = if (LisaAlwaysOnWakeController.isEnabled(applicationContext)) {
            "Wake Pad ON — $packStatus"
        } else {
            "Home ke baad bhi guard active — $packStatus"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lisa Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "LisaWakeGuard"
        private const val VOSK_ENGINE_NAME = "Vosk en-us small (offline)"
        const val CHANNEL_ID = "lisa_wake_guard_channel"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.lisa.ai.action.START_WAKE_GUARD"
        const val ACTION_STOP = "com.lisa.ai.action.STOP_WAKE_GUARD"
        const val ACTION_WAKE_GLOW = "com.lisa.ai.action.WAKE_GLOW"
        private const val PREFS_NAME = "lisa_wake_guard_prefs"
        private const val KEY_ENABLED = "wake_guard_enabled"

        @Volatile
        private var onWakeCallback: (() -> Unit)? = null

        @Volatile
        private var registeredDetector: LisaWakeWordDetector? = null

        @Volatile
        private var voiceBusy: Boolean = false

        @Volatile
        private var lastVoskStatus: String = ""

        fun setOnWakeCallback(callback: (() -> Unit)?) {
            onWakeCallback = callback
        }

        fun registerWakeDetector(detector: LisaWakeWordDetector?) {
            registeredDetector = detector
        }

        /**
         * Called by the host while Lisa is listening or speaking. Pauses the wake mic loop so
         * Lisa's own voice cannot self-trigger wake and barge-in/lip-sync stay owned by the
         * voice controller (silence => mouth closed).
         */
        fun setVoiceBusy(busy: Boolean) {
            if (voiceBusy != busy) {
                voiceBusy = busy
                runCatching { LisaWakeWordEngine.setPaused(busy) }
            }
        }

        fun isVoiceBusy(): Boolean = voiceBusy

        fun lastVoskStatus(): String = lastVoskStatus

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun setEnabled(context: Context, enabled: Boolean) {
            safeSetEnabled(context, enabled)
        }

        fun triggerWakeGlow(context: Context) {
            val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
                action = ACTION_WAKE_GLOW
            }
            runCatching { context.startService(intent) }
        }

        fun triggerWakeNow() {
            onWakeCallback?.invoke()
        }

        fun safeSetEnabled(context: Context, enabled: Boolean): Result<Unit> = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()

            val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
                action = if (enabled) ACTION_START else ACTION_STOP
            }
            if (enabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } else {
                context.startService(intent)
            }
            Unit
        }.onFailure { err ->
            Log.w(TAG, "Wake guard toggle fallback: ${err.javaClass.simpleName}")
        }
    }
}
